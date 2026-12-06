package com.timeplanner.plan.chat;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.entity.PlanChatMessage;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanChatMessageMapper;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * generate 的数据库级幂等与异步竞态闭环（《B1 方案》§4.3）
 *
 * 执行令牌两种：
 * - FAILED 重试：`UPDATE ... WHERE status='FAILED'` 条件更新，并发只有一个成功；
 * - 死任务接管：`UPDATE ... WHERE generation_attempt=<读到的值>` 单调 CAS，只有一个取得重启授权。
 * 租约（generation_lease_until）只在本类写入，生成流程内部从不刷新它 —— 不会被"生成中的其他更新"误续期。
 *
 * 本方法整体在一个短事务里：锁会话行 → 判定 → 落计划/写回 plan_id → 提交；异步生成在事务提交后由调用方触发。
 */
@Service
public class PlanChatGenerateService {

    private static final Logger log = LoggerFactory.getLogger(PlanChatGenerateService.class);

    /** 结果：error 非空表示需要以 400 返回；launch=true 表示调用方应触发 generateAsync */
    public record Outcome(Long planId, boolean launch, String error) {

        static Outcome wait(Long planId) {
            return new Outcome(planId, false, null);
        }

        static Outcome launch(Long planId) {
            return new Outcome(planId, true, null);
        }

        static Outcome reject(String error) {
            return new Outcome(null, false, error);
        }
    }

    private final PlanChatSessionMapper sessionMapper;
    private final PlanChatMessageMapper messageMapper;
    private final StudyPlanMapper planMapper;
    private final int leaseMinutes;

    public PlanChatGenerateService(PlanChatSessionMapper sessionMapper,
                                   PlanChatMessageMapper messageMapper,
                                   StudyPlanMapper planMapper,
                                   @Value("${timeplanner.plan.chat.stale-generating-minutes:20}") int leaseMinutes) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.planMapper = planMapper;
        this.leaseMinutes = leaseMinutes;
    }

    @Transactional(rollbackFor = Exception.class)
    public Outcome prepare(Long userId, Long sessionId) {
        PlanChatSession session = sessionMapper.selectByIdForUpdate(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            throw new ChatApiException(404, "会话不存在或已删除");
        }
        if (PlanChatSession.STATUS_CLOSED.equals(session.getStatus())) {
            throw new ChatApiException(409, StageTexts.CLOSED);
        }
        PlanChatStateMachine.assertLegal(session);

        Map<String, Object> slots = ChatSlotCodec.parse(session.getSlots());
        StudyPlan plan = resolvePlan(session);
        LocalDateTime now = LocalDateTime.now();

        if (plan == null) {
            List<String> missing = ChatSlotCodec.validateRequiredSlots(slots, session.getExamProfileJson());
            if (!missing.isEmpty()) {
                if (missing.contains(ChatSlotCodec.EXAM_PROJECTION)) {
                    backToSubjects(session, slots);
                    return Outcome.reject(StageTexts.EXAM_PROJECTION_STALE);
                }
                return Outcome.reject(StageTexts.missingOnGenerate(ChatSlotCodec.missingText(missing)));
            }
            LocalDate deadline = ChatSlotCodec.deadline(slots);
            if (deadline == null || !deadline.isAfter(ChatDateParser.today())) {
                backToDeadline(session, slots);
                return Outcome.reject(StageTexts.DEADLINE_EXPIRED_ON_GENERATE);
            }

            // 已过科目覆盖全部科目：不允许生成空科目计划，回跳 EXAM_PROFILE 重选已过科目。
            // 正常路径在 ChatConfirmOps.setExamDimensions 提交时已拦截，此处兜底旧会话数据。
            List<String> subjects = ChatSlotCodec.subjects(slots);
            if (!subjects.isEmpty() && ChatSlotCodec.subjectsExcludingPassed(
                    subjects, ChatSlotCodec.passedSubjects(slots)).isEmpty()) {
                backToPassedSubjects(session, slots);
                return Outcome.reject(StageTexts.PASSED_COVERS_ALL);
            }

            StudyPlan created = createPlan(session, slots, now);
            if (created == null) {
                // 并发第二请求撞 uk_chat_session：复用已存在的计划，转入状态判定
                plan = resolvePlan(session);
                if (plan == null) {
                    return Outcome.reject("生成计划失败，请重试");
                }
            } else {
                markSessionGenerating(session, slots, created.getId(), StageTexts.GENERATING);
                log.info("[PlanChat] 新建计划 planId={} sessionId={}", created.getId(), sessionId);
                return Outcome.launch(created.getId());
            }
        }

        return decide(session, slots, plan, LocalDateTime.now());
    }

    /* ------------------------------ 分支判定 ------------------------------ */

    private Outcome decide(PlanChatSession session, Map<String, Object> slots,
                           StudyPlan plan, LocalDateTime now) {
        String status = plan.getStatus();

        if (StudyPlan.STATUS_GENERATING.equals(status)) {
            boolean leaseAlive = plan.getGenerationLeaseUntil() != null
                    && plan.getGenerationLeaseUntil().isAfter(now);
            if (leaseAlive) {
                return Outcome.wait(plan.getId());
            }
            // 租约过期：视为死任务，attempt CAS 争取唯一重启权
            int attempt = plan.getGenerationAttempt() == null ? 0 : plan.getGenerationAttempt();
            UpdateWrapper<StudyPlan> uw = new UpdateWrapper<StudyPlan>()
                    .eq("id", plan.getId())
                    .eq("deleted", 0)
                    .eq("generation_attempt", attempt)
                    .setSql("generation_attempt = generation_attempt + 1")
                    .set("generation_lease_until", now.plusMinutes(leaseMinutes))
                    // 刷新 updated_at：超时兜底以它为"本轮生成开始时间"，否则老计划接管会被立即判死
                    .set("updated_at", now);
            int rows = planMapper.update(null, uw);
            if (rows == 1) {
                log.warn("[PlanChat] 接管死任务 planId={} sessionId={} attempt={}",
                        plan.getId(), session.getId(), attempt + 1);
                markSessionGenerating(session, slots, plan.getId(), StageTexts.GENERATE_RETRY);
                return Outcome.launch(plan.getId());
            }
            return Outcome.wait(plan.getId());
        }

        if (StudyPlan.STATUS_FAILED.equals(status)) {
            UpdateWrapper<StudyPlan> uw = new UpdateWrapper<StudyPlan>()
                    .eq("id", plan.getId())
                    .eq("deleted", 0)
                    .eq("status", StudyPlan.STATUS_FAILED)
                    .set("status", StudyPlan.STATUS_GENERATING)
                    .set("generation_lease_until", now.plusMinutes(leaseMinutes))
                    // 刷新 updated_at：超时兜底以它为"本轮生成开始时间"，否则老计划重试会被立即判死
                    .set("updated_at", now)
                    .setSql("generation_attempt = generation_attempt + 1");
            int rows = planMapper.update(null, uw);
            if (rows == 1) {
                log.info("[PlanChat] 失败计划重试 planId={} sessionId={}", plan.getId(), session.getId());
                markSessionGenerating(session, slots, plan.getId(), StageTexts.GENERATE_RETRY);
                return Outcome.launch(plan.getId());
            }
            // 并发重试已被别人翻转：直接返回快照，不重复触发
            return Outcome.wait(plan.getId());
        }

        // DRAFT / CONFIRMED / PAUSED / COMPLETED：终态幂等返回，不重跑
        if (!PlanChatSession.STATUS_GENERATING.equals(session.getStatus())) {
            markSessionGenerating(session, slots, plan.getId(), StageTexts.GENERATING);
        }
        return Outcome.wait(plan.getId());
    }

    /* ------------------------------ 落库动作 ------------------------------ */

    private StudyPlan resolvePlan(PlanChatSession session) {
        if (session.getPlanId() != null) {
            StudyPlan byId = planMapper.selectById(session.getPlanId());
            if (byId != null) {
                return byId;
            }
        }
        // 崩溃恢复：计划已插入但 session.plan_id 尚未写回时，按唯一锚点反查
        return planMapper.selectOne(new QueryWrapper<StudyPlan>()
                .eq("chat_session_id", session.getId()).last("LIMIT 1"));
    }

    private StudyPlan createPlan(PlanChatSession session, Map<String, Object> slots, LocalDateTime now) {
        StudyPlan plan = new StudyPlan();
        plan.setUserId(session.getUserId());
        plan.setTitle(ChatSlotCodec.title(slots));
        plan.setGoalType(GoalType.parse(ChatSlotCodec.goalType(slots)).toPlanGoalType());
        plan.setDeadline(ChatSlotCodec.deadline(slots));
        plan.setWeeklyHours(ChatSlotCodec.weeklyHours(slots));
        plan.setBaseLevel(resolveBaseLevel(slots));
        // 已过科目不生成任务：落库科目即“待考科目”（全部已过已在 prepare 拦截，此处不会得到空集）
        plan.setSubjects(ChatSlotCodec.subjectsExcludingPassed(
                ChatSlotCodec.subjects(slots), ChatSlotCodec.passedSubjects(slots)));
        plan.setReferenceMaterial(ChatSlotCodec.material(slots));
        // 模块 D v2：EXAM 专属维度持久化（配置驱动；无维度时保持 null，等价表单通道）
        Map<String, String> dims = ChatSlotCodec.examDimensions(slots);
        plan.setExamDimensions(dims.isEmpty() ? null : dims);
        plan.setStatus(StudyPlan.STATUS_GENERATING);
        plan.setCurrentVersion(1);
        plan.setChatSessionId(session.getId());
        plan.setGenerationAttempt(1);
        plan.setGenerationLeaseUntil(now.plusMinutes(leaseMinutes));
        try {
            planMapper.insert(plan);
            return plan;
        } catch (DuplicateKeyException e) {
            log.info("[PlanChat] 并发创建命中 uk_chat_session，复用既有计划 sessionId={}", session.getId());
            return null;
        }
    }

    /** 先关联落库（plan_id + status/stage），再由调用方在事务外触发异步生成 */
    private void markSessionGenerating(PlanChatSession session, Map<String, Object> slots,
                                       Long planId, String agentText) {
        int rows = sessionMapper.casUpdate(
                session.getId(),
                session.getVersion(),
                ChatStage.GENERATING.name(),
                ChatSlotCodec.toJson(slots),
                planId,
                PlanChatSession.STATUS_GENERATING,
                session.getDegraded(),
                session.getDegradeStreak(),
                session.getMsgCount());
        if (rows == 0) {
            throw new ChatApiException(409, "会话已更新，请重新提交");
        }
        PlanChatMessage agent = new PlanChatMessage();
        agent.setSessionId(session.getId());
        agent.setRole(PlanChatMessage.ROLE_AGENT);
        agent.setContent(agentText);
        agent.setStage(ChatStage.GENERATING.name());
        messageMapper.insert(agent);
    }

    /** 日期已过期：回跳 DEADLINE 再拒绝（用户改完直接重试即可） */
    private void backToDeadline(PlanChatSession session, Map<String, Object> slots) {
        ChatSlotCodec.clearPending(slots);
        ChatSlotCodec.setReturnSummary(slots, false);
        int rows = sessionMapper.casUpdate(
                session.getId(),
                session.getVersion(),
                ChatStage.DEADLINE.name(),
                ChatSlotCodec.toJson(slots),
                session.getPlanId(),
                PlanChatSession.STATUS_OPEN,
                session.getDegraded(),
                session.getDegradeStreak(),
                session.getMsgCount());
        if (rows == 0) {
            throw new ChatApiException(409, "会话已更新，请重新提交");
        }
        PlanChatMessage agent = new PlanChatMessage();
        agent.setSessionId(session.getId());
        agent.setRole(PlanChatMessage.ROLE_AGENT);
        agent.setContent(StageTexts.DEADLINE_EXPIRED_ON_GENERATE);
        agent.setStage(ChatStage.DEADLINE.name());
        messageMapper.insert(agent);
    }

    /** 已过科目覆盖全部科目：清空该维度并回跳 EXAM_PROFILE，由维度流程重问已过科目 */
    private void backToPassedSubjects(PlanChatSession session, Map<String, Object> slots) {
        ChatSlotCodec.putPassedSubjects(slots, "");
        ChatSlotCodec.clearPending(slots);
        ChatSlotCodec.setReturnSummary(slots, false);
        int rows = sessionMapper.casUpdate(
                session.getId(),
                session.getVersion(),
                ChatStage.EXAM_PROFILE.name(),
                ChatSlotCodec.toJson(slots),
                session.getPlanId(),
                PlanChatSession.STATUS_OPEN,
                session.getDegraded(),
                session.getDegradeStreak(),
                session.getMsgCount());
        if (rows == 0) {
            throw new ChatApiException(409, "会话已更新，请重新提交");
        }
        PlanChatMessage agent = new PlanChatMessage();
        agent.setSessionId(session.getId());
        agent.setRole(PlanChatMessage.ROLE_AGENT);
        agent.setContent(StageTexts.PASSED_COVERS_ALL);
        agent.setStage(ChatStage.EXAM_PROFILE.name());
        messageMapper.insert(agent);
    }

    /** overall 为 null（跳过/不确定）→ 系统默认 ZERO；不是用户自评 */
    static String resolveBaseLevel(Map<String, Object> slots) {
        String level = ChatSlotCodec.baseLevel(slots);
        return level == null || level.isBlank() ? "ZERO" : level;
    }

    /** 投影不一致：回跳 SUBJECT_CONFIRM，提示用户重新确认科目 */
    private void backToSubjects(PlanChatSession session, Map<String, Object> slots) {
        ChatSlotCodec.setReturnSummary(slots, false);
        int rows = sessionMapper.casUpdate(
                session.getId(),
                session.getVersion(),
                ChatStage.SUBJECT_CONFIRM.name(),
                ChatSlotCodec.toJson(slots),
                session.getPlanId(),
                PlanChatSession.STATUS_OPEN,
                session.getDegraded(),
                session.getDegradeStreak(),
                session.getMsgCount());
        if (rows == 0) {
            throw new ChatApiException(409, "会话已更新，请重新提交");
        }
        PlanChatMessage agent = new PlanChatMessage();
        agent.setSessionId(session.getId());
        agent.setRole(PlanChatMessage.ROLE_AGENT);
        agent.setContent(StageTexts.EXAM_PROJECTION_STALE);
        agent.setStage(ChatStage.SUBJECT_CONFIRM.name());
        messageMapper.insert(agent);
    }
}
