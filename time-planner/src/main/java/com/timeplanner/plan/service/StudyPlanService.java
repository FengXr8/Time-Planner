package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.entity.Category;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.plan.dto.*;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskType;
import com.timeplanner.plan.dispatch.DispatchService;
import com.timeplanner.plan.dispatch.dto.DispatchPreviewVO;
import com.timeplanner.plan.dispatch.dto.DispatchResultVO;
import com.timeplanner.plan.dispatch.dto.PlanProgressVO;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO;
import com.timeplanner.plan.replan.dto.ReplanConfirmRequest;
import com.timeplanner.plan.replan.dto.ReplanResultVO;
import com.timeplanner.plan.replan.dto.ReplanVersionVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.timeplanner.plan.replan.service.ReplanService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 学习计划服务（模块 D 边界：到 DRAFT 为止；confirm/下发/重排归模块 E）
 * 归属红线：一切操作按 JWT 中的 userId，不信任前端传入
 */
@Service
public class StudyPlanService {

    private static final Logger log = LoggerFactory.getLogger(StudyPlanService.class);

    private final StudyPlanMapper studyPlanMapper;
    private final PlanTaskMapper planTaskMapper;
    private final CategoryMapper categoryMapper;
    private final PlanGenerateService generateService;
    private final PlanTreeService treeService;
    private final DispatchService dispatchService;
    private final ReplanService replanService;
    private final boolean llmEnabled;

    public StudyPlanService(StudyPlanMapper studyPlanMapper, PlanTaskMapper planTaskMapper,
                            CategoryMapper categoryMapper,
                            PlanGenerateService generateService, PlanTreeService treeService,
                            DispatchService dispatchService, ReplanService replanService,
                            @Value("${timeplanner.plan.generator:rule}") String generator) {
        this.studyPlanMapper = studyPlanMapper;
        this.planTaskMapper = planTaskMapper;
        this.categoryMapper = categoryMapper;
        this.generateService = generateService;
        this.treeService = treeService;
        this.dispatchService = dispatchService;
        this.replanService = replanService;
        this.llmEnabled = "llm".equalsIgnoreCase(generator);
    }

    /**
     * 校验周末投入不超过每周总时长。
     * weekendHours 为 null 时跳过（兼容存量），否则必须 ≤ weeklyHours。
     */
    private void validateWeekendHours(BigDecimal weeklyHours, BigDecimal weekendHours) {
        if (weekendHours != null && weeklyHours != null
                && weekendHours.compareTo(weeklyHours) > 0) {
            throw new BizException(1013, "周末投入（" + weekendHours + "h）不能超过每周总时长（" + weeklyHours + "h）");
        }
    }

    /** 创建：落 GENERATING + 触发异步生成；线程池拒绝时同步置 FAILED */
    public PlanDetailVO create(Long userId, PlanCreateRequest req) {
        validateWeekendHours(req.getWeeklyHours(), req.getWeekendHours());
        if (req.getCategoryId() != null) {
            Category c = categoryMapper.selectById(req.getCategoryId());
            if (c == null || !c.getUserId().equals(userId)) {
                throw new BizException(1006, "分类不存在或无权限");
            }
        }

        StudyPlan plan = new StudyPlan();
        plan.setUserId(userId);
        plan.setTitle(req.getTitle().trim());
        plan.setGoalType(req.getGoalType());
        plan.setCategoryId(req.getCategoryId());
        plan.setDeadline(req.getDeadline());
        plan.setWeeklyHours(req.getWeeklyHours());
        plan.setWeekendHours(req.getWeekendHours());
        plan.setBaseLevel(req.getBaseLevel());
        plan.setSubjects(req.getSubjects());
        plan.setReferenceMaterial(req.getReferenceMaterial());
        plan.setStatus(StudyPlan.STATUS_GENERATING);
        plan.setCurrentVersion(1);
        studyPlanMapper.insert(plan);

        triggerGenerateAfterCommit(plan.getId());
        return detail(userId, plan.getId());
    }

    /**
     * 异步生成必须在事务提交后触发：copy() 等事务内调用方在提交前插入的主表行，
     * 异步线程读不到（selectById 返回 null 会静默跳过），计划将永久停留 GENERATING。
     */
    private void triggerGenerateAfterCommit(Long planId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    startGenerate(planId);
                }
            });
            return;
        }
        startGenerate(planId);
    }

    /** 线程池拒绝时同步置 FAILED，保证前端轮询必见终态 */
    private void startGenerate(Long planId) {
        try {
            generateService.generateAsync(planId);
        } catch (TaskRejectedException e) {
            log.error("[Plan] 生成线程池已满，planId={} 置 FAILED", planId);
            generateService.markFailed(planId);
        }
    }

    /** 我的计划列表（新建在前；FAILED 不再过滤，交由前端红色标记并提供删除） */
    public List<PlanVO> list(Long userId) {
        return studyPlanMapper.selectList(new QueryWrapper<StudyPlan>()
                        .eq("user_id", userId).orderByDesc("id"))
                .stream().map(p -> {
                    PlanVO vo = PlanVO.from(p);
                    vo.setLlmEnabled(llmEnabled);
                    return vo;
                }).toList();
    }

    /** 详情（轮询复用）：跨用户 404 语义 */
    public PlanDetailVO detail(Long userId, Long id) {
        StudyPlan plan = getOwned(userId, id);
        PlanDetailVO vo = new PlanDetailVO();
        PlanVO base = PlanVO.from(plan);
        // 拷贝公共字段
        vo.setId(base.getId());
        vo.setTitle(base.getTitle());
        vo.setGoalType(base.getGoalType());
        vo.setCategoryId(base.getCategoryId());
        vo.setDeadline(base.getDeadline());
        vo.setWeeklyHours(base.getWeeklyHours());
        vo.setWeekendHours(base.getWeekendHours());
        vo.setBaseLevel(base.getBaseLevel());
        vo.setSubjects(base.getSubjects());
        vo.setStatus(base.getStatus());
        vo.setGenerator(base.getGenerator());
        vo.setCreateMode(base.getCreateMode());
        vo.setCurrentVersion(base.getCurrentVersion());
        vo.setCreatedAt(base.getCreatedAt());
        vo.setReferenceMaterial(plan.getReferenceMaterial());
        vo.setLlmEnabled(llmEnabled);

        List<PlanTreeService.PhaseWithTasks> tree = treeService.loadTree(plan.getId(), plan.getCurrentVersion());
        vo.setPhases(tree.stream().map(pt -> {
            PlanDetailVO.PhaseVO pvo = new PlanDetailVO.PhaseVO();
            pvo.setId(pt.phase().getId());
            pvo.setSeq(pt.phase().getSeq());
            pvo.setName(pt.phase().getName());
            pvo.setGoal(pt.phase().getGoal());
            pvo.setTasks(pt.tasks().stream().map(t -> {
                PlanDetailVO.TaskVO tvo = new PlanDetailVO.TaskVO();
                tvo.setId(t.getId());
                tvo.setSubject(t.getSubject());
                tvo.setTitle(t.getTitle());
                tvo.setCompletionCriteria(t.getCompletionCriteria());
                tvo.setEstMinutes(t.getEstMinutes());
                tvo.setPriority(t.getPriority());
                tvo.setTaskType(t.getTaskType());
                tvo.setStatus(t.getStatus());
                tvo.setCompletedAt(t.getCompletedAt());
                return tvo;
            }).toList());
            return pvo;
        }).toList());
        return vo;
    }

    /** DRAFT 全量替换编辑：仅草稿态可编辑；防空树；事务内删旧插新 */
    public PlanDetailVO updateTree(Long userId, Long id, PlanTreeUpdateRequest req) {
        StudyPlan plan = getOwned(userId, id);
        if (!StudyPlan.STATUS_DRAFT.equals(plan.getStatus())) {
            throw new BizException(1009, "仅草稿（DRAFT）状态的计划支持编辑");
        }

        PlanSuggestion suggestion = new PlanSuggestion(plan.getTitle(), req.getPhases().stream()
                .map(p -> new PhaseSuggestion(p.getName().trim(), p.getGoal(), p.getTasks().stream()
                        .map(t -> new TaskSuggestion(t.getSubject(), t.getTitle().trim(),
                                t.getCompletionCriteria(), t.getEstMinutes(), t.getPriority(),
                                TaskType.from(t.getTaskType())))
                        .toList()))
                .toList());

        // 手工编辑与生成结果使用同一套硬约束，避免绕过 L2 提交超大/超预算计划
        int taskCount = suggestion.phases().stream().mapToInt(p -> p.tasks().size()).sum();
        if (taskCount > PlanRuleValidator.MAX_TASKS) {
            throw new BizException(1001, "任务总数不能超过 " + PlanRuleValidator.MAX_TASKS + " 条");
        }
        int totalMinutes = suggestion.phases().stream()
                .flatMap(p -> p.tasks().stream())
                .mapToInt(t -> t.estMinutes() == null ? 0 : t.estMinutes())
                .sum();
        int budgetMinutes = PlanContext.from(plan).budgetMinutes();
        if (budgetMinutes > 0 && totalMinutes > Math.round(budgetMinutes * 1.1)) {
            throw new BizException(1001, "任务总时长 " + totalMinutes + " 分钟超过预算 "
                    + budgetMinutes + " 分钟（允许 10% 浮动）");
        }

        treeService.replaceTree(plan.getId(), plan.getCurrentVersion(), suggestion);
        saveMetaIfChanged(plan, req);
        return detail(userId, id);
    }

    /** 参数编辑：deadline / weeklyHours / weekendHours 仅在显式传入且与当前值不同时更新主表 */
    private void saveMetaIfChanged(StudyPlan plan, PlanTreeUpdateRequest req) {
        BigDecimal effWeekly = req.getWeeklyHours() != null ? req.getWeeklyHours() : plan.getWeeklyHours();
        BigDecimal effWeekend = req.getWeekendHours() != null ? req.getWeekendHours() : plan.getWeekendHours();
        validateWeekendHours(effWeekly, effWeekend);
        boolean metaChanged = false;
        StudyPlan meta = new StudyPlan();
        meta.setId(plan.getId());
        if (req.getDeadline() != null && !req.getDeadline().equals(plan.getDeadline())) {
            meta.setDeadline(req.getDeadline());
            metaChanged = true;
        }
        if (req.getWeeklyHours() != null
                && (plan.getWeeklyHours() == null
                || req.getWeeklyHours().compareTo(plan.getWeeklyHours()) != 0)) {
            meta.setWeeklyHours(req.getWeeklyHours());
            metaChanged = true;
        }
        if (req.getWeekendHours() != null
                && (plan.getWeekendHours() == null
                || req.getWeekendHours().compareTo(plan.getWeekendHours()) != 0)) {
            meta.setWeekendHours(req.getWeekendHours());
            metaChanged = true;
        }
        if (metaChanged) {
            studyPlanMapper.updateById(meta);
        }
    }

    /**
     * 确认计划并下发（模块 E）：DRAFT → CONFIRMED + 装填到日
     * 行锁与幂等静默返回在 DispatchService 内（同一事务）。
     */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirm(Long userId, Long id) {
        return confirm(userId, id, null);
    }

    /** startFrom：TODAY / TOMORROW（null 走配置默认），用于选择下发起始日 */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirm(Long userId, Long id, String startFrom) {
        StudyPlan plan = getOwned(userId, id);
        return dispatchService.confirmAndDispatch(plan, startFrom);
    }

    /** 暂停：CONFIRMED → PAUSED，明天及以后的计划投影逻辑删除 */
    @Transactional(rollbackFor = Exception.class)
    public void pause(Long userId, Long id) {
        dispatchService.pause(getOwned(userId, id));
    }

    /** 恢复：PAUSED → CONFIRMED，复活投影并重新装填剩余任务 */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO resume(Long userId, Long id) {
        return dispatchService.resume(getOwned(userId, id));
    }

    /**
     * 已确认/已暂停计划的参数调整：只写主表，不触发重排。
     * 调整后由前端再调 redispatch 让延期任务重新装填。
     */
    @Transactional(rollbackFor = Exception.class)
    public PlanDetailVO updateParams(Long userId, Long id, PlanParamsUpdateRequest req) {
        StudyPlan plan = getOwned(userId, id);
        if (!StudyPlan.STATUS_CONFIRMED.equals(plan.getStatus())
                && !StudyPlan.STATUS_PAUSED.equals(plan.getStatus())) {
            throw new BizException(1009, "仅已确认或已暂停的计划支持调整参数");
        }
        if (req.getDeadline() == null && req.getWeeklyHours() == null && req.getWeekendHours() == null) {
            throw new BizException(1013, "请至少修改截止日期、每周投入或周末投入中的一项");
        }
        BigDecimal effWeekly = req.getWeeklyHours() != null ? req.getWeeklyHours() : plan.getWeeklyHours();
        BigDecimal effWeekend = req.getWeekendHours() != null ? req.getWeekendHours() : plan.getWeekendHours();
        validateWeekendHours(effWeekly, effWeekend);
        StudyPlan meta = new StudyPlan();
        meta.setId(plan.getId());
        if (req.getDeadline() != null) {
            meta.setDeadline(req.getDeadline());
        }
        if (req.getWeeklyHours() != null) {
            meta.setWeeklyHours(req.getWeeklyHours());
        }
        if (req.getWeekendHours() != null) {
            meta.setWeekendHours(req.getWeekendHours());
        }
        studyPlanMapper.updateById(meta);
        return detail(userId, id);
    }

    /** 重新排期：延期任务回待排后重排；PAUSED 调用隐含恢复（状态推进 CONFIRMED） */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO redispatch(Long userId, Long id, String startFrom) {
        return dispatchService.redispatch(getOwned(userId, id), startFrom);
    }

    /** 完成：CONFIRMED/PAUSED → COMPLETED */
    @Transactional(rollbackFor = Exception.class)
    public void complete(Long userId, Long id) {
        dispatchService.complete(getOwned(userId, id));
    }

    /**
     * 删除未下发计划（DRAFT / GENERATING / FAILED）。
     * 实现约束：
     * 1) 状态条件更新：deleteIfNotDispatched 仅在状态属于允许集合且未删除时置 deleted=1，
     *    若受影响行数为 0，说明状态已被并发推进（如 GENERATING→DRAFT/CONFIRMED）或已被删除，抛 1009。
     * 2) 级联清理：study_plan 逻辑删除（保留审计），plan_phase/plan_task 物理删除（表无 deleted 字段）。
     * 3) 与生成任务并发安全：generateAsync 先以 status+generation_attempt 条件抢占 DRAFT，
     *    成功后才在同一事务内落树；若删除先置 deleted=1 或重试已递增 attempt，守卫返回 0 行，
     *    本次结果整体丢弃且不写任何阶段/任务，不会产生孤儿数据，也不会覆盖新一轮结果。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long id) {
        StudyPlan plan = getOwned(userId, id);
        if (!StudyPlan.STATUS_DRAFT.equals(plan.getStatus())
                && !StudyPlan.STATUS_GENERATING.equals(plan.getStatus())
                && !StudyPlan.STATUS_FAILED.equals(plan.getStatus())) {
            throw new BizException(1009, "仅未下发（草稿/生成中/生成失败）的计划支持删除");
        }
        int affected = studyPlanMapper.deleteIfNotDispatched(id);
        if (affected == 0) {
            // 状态在 getOwned 之后被并发推进（如 GENERATING→DRAFT→CONFIRMED），重新读取后给出准确提示
            StudyPlan latest = studyPlanMapper.selectById(id);
            String status = latest != null ? latest.getStatus() : "未知";
            throw new BizException(1009, "计划状态已变更为 " + status + "，不允许删除");
        }
        treeService.deleteTree(id);
        log.info("[Plan] 未下发计划已删除 planId={} status={}", id, plan.getStatus());
    }

    /**
     * 复制 DRAFT 计划：复用原计划参数（标题追加" 副本"），新建计划走 GENERATING + 异步生成。
     * 不复制旧阶段/任务树，由生成器重新产出，便于用户微调参数后重新生成。
     */
    @Transactional(rollbackFor = Exception.class)
    public PlanDetailVO copy(Long userId, Long id) {
        StudyPlan src = getOwned(userId, id);
        if (!StudyPlan.STATUS_DRAFT.equals(src.getStatus())) {
            throw new BizException(1009, "仅草稿（DRAFT）状态的计划支持复制");
        }
        PlanCreateRequest req = new PlanCreateRequest();
        req.setTitle(src.getTitle() + " 副本");
        req.setGoalType(src.getGoalType());
        req.setCategoryId(src.getCategoryId());
        req.setDeadline(src.getDeadline());
        req.setWeeklyHours(src.getWeeklyHours());
        req.setWeekendHours(src.getWeekendHours());
        req.setBaseLevel(src.getBaseLevel());
        req.setSubjects(src.getSubjects());
        req.setReferenceMaterial(src.getReferenceMaterial());
        return create(userId, req);
    }

    /** 进度统计（模块 F 前置）：手动清单计划不预先下发，按 plan_task 的 DONE/总数 计口径 */
    public PlanProgressVO progress(Long userId, Long id) {
        StudyPlan plan = getOwned(userId, id);
        if (StudyPlan.CREATE_MODE_MANUAL.equals(plan.getCreateMode())) {
            return manualProgress(plan);
        }
        return dispatchService.progress(plan);
    }

    /**
     * 手动清单计划口径：totalTasks=当前版本非 ARCHIVED 任务数，doneCount=DONE 数，
     * dispensedCount 取 totalTasks（未预先下发，但详情页"已完成 X / Y 项任务"需要 Y=总数），
     * completionRate=done/total*100（2 位小数），nextTaskTitle=第一条 PENDING 标题。
     */
    private PlanProgressVO manualProgress(StudyPlan plan) {
        List<PlanTask> tasks = planTaskMapper.selectList(new QueryWrapper<PlanTask>()
                .eq("plan_id", plan.getId())
                .eq("version", plan.getCurrentVersion())
                .ne("status", PlanTask.STATUS_ARCHIVED));
        int total = tasks.size();
        int done = (int) tasks.stream().filter(t -> PlanTask.STATUS_DONE.equals(t.getStatus())).count();
        int delayed = (int) tasks.stream().filter(t -> PlanTask.STATUS_DELAYED.equals(t.getStatus())).count();
        int pending = (int) tasks.stream().filter(t -> PlanTask.STATUS_PENDING.equals(t.getStatus())).count();
        BigDecimal rate = total == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(done).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
        String nextTaskTitle = tasks.stream()
                .filter(t -> PlanTask.STATUS_PENDING.equals(t.getStatus()))
                .map(PlanTask::getTitle)
                .findFirst().orElse(null);
        return new PlanProgressVO(total, total, done, delayed, pending, rate, null, null, nextTaskTitle);
    }

    /**
     * 最近一次调度结果（学习计划页底部横幅）：
     * 一条 SQL 在 Mapper 内完成，优先最近 replan_log，兜底最近确认计划，都无返回 null。
     */
    public RecentDispatchVO recentDispatch(Long userId) {
        return studyPlanMapper.selectRecentDispatch(userId);
    }

    /**
     * 执行情况排期明细（只读）：一次查询当前版本全量任务后内存分流。
     * DISPENSED/DONE 按 dispensedDate 升序分组；DELAYED/PENDING 单列。
     */
    public PlanScheduleVO schedule(Long userId, Long planId) {
        StudyPlan plan = getOwned(userId, planId);
        List<PlanScheduleVO.TaskItem> tasks =
                planTaskMapper.selectScheduleTasks(planId, plan.getCurrentVersion());

        PlanScheduleVO vo = new PlanScheduleVO();
        vo.setPlanId(planId);
        vo.setPlanStatus(plan.getStatus());
        vo.setDays(new ArrayList<>());
        vo.setDelayed(tasks.stream().filter(t -> PlanTask.STATUS_DELAYED.equals(t.getStatus())).toList());
        vo.setPending(tasks.stream().filter(t -> PlanTask.STATUS_PENDING.equals(t.getStatus())).toList());

        Map<LocalDate, List<PlanScheduleVO.TaskItem>> byDate = new TreeMap<>();
        tasks.stream()
                .filter(t -> t.getDispensedDate() != null)
                .filter(t -> PlanTask.STATUS_DISPENSED.equals(t.getStatus())
                        || PlanTask.STATUS_DONE.equals(t.getStatus()))
                .forEach(t -> byDate.computeIfAbsent(t.getDispensedDate(), k -> new ArrayList<>()).add(t));
        byDate.forEach((date, list) -> {
            PlanScheduleVO.DayGroup group = new PlanScheduleVO.DayGroup();
            group.setDate(date);
            group.setTotalMinutes(list.stream()
                    .mapToInt(t -> t.getEstMinutes() == null ? 0 : t.getEstMinutes()).sum());
            group.setTasks(list);
            vo.getDays().add(group);
        });
        if (!vo.getDays().isEmpty()) {
            vo.setFirstDate(vo.getDays().get(0).getDate());
            vo.setLastDate(vo.getDays().get(vo.getDays().size() - 1).getDate());
        }
        return vo;
    }

    /** 下发预览（只算不写） */
    public DispatchPreviewVO preview(Long userId, Long id) {
        return dispatchService.preview(getOwned(userId, id));
    }

    /** 下发预览（指定起始日 TODAY / TOMORROW） */
    public DispatchPreviewVO preview(Long userId, Long id, String startFrom) {
        return dispatchService.preview(getOwned(userId, id), startFrom);
    }

    /** 滚动重排预览（模块 E，只读不落库）：统计摘要 + 候选集 + 禁独占排程 + 裁剪编排 + diff + hash */
    public ReplanPreviewVO replanPreview(Long userId, Long id) {
        return replanService.preview(getOwned(userId, id));
    }

    /** 原子确认重排：锁、快照 CAS、版本替换和审计日志由 ReplanService 同事务完成。 */
    public ReplanResultVO replanConfirm(Long userId, Long id, ReplanConfirmRequest req) {
        return replanService.confirm(userId, id, req);
    }

    /** 版本时间线：plan_task 按 version 派生 + replan_log 留档 */
    public List<ReplanVersionVO> versions(Long userId, Long id) {
        return replanService.versions(getOwned(userId, id));
    }

    private StudyPlan getOwned(Long userId, Long id) {
        StudyPlan plan = studyPlanMapper.selectById(id);
        if (plan == null || !plan.getUserId().equals(userId)) {
            throw new BizException(1006, "计划不存在或无权限");
        }
        return plan;
    }
}
