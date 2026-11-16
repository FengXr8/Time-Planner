package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatConfirmRequest;
import com.timeplanner.plan.chat.dto.ChatMessageVO;
import com.timeplanner.plan.chat.dto.ChatSendRequest;
import com.timeplanner.plan.chat.dto.ChatSessionBrief;
import com.timeplanner.plan.chat.dto.ChatSessionVO;
import com.timeplanner.plan.chat.entity.PlanChatMessage;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandlerRegistry;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanChatMessageMapper;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanGenerateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 对话层编排（《B1 方案》§4 / §5）
 *
 * 三条不变量：
 * 1. 会话锁只在毫秒级事务内持有，LLM 调用一律在事务外；
 * 2. 消息 + 阶段 + 轮数 由 ChatCommitService 一次事务原子提交；
 * 3. 生成状态以 study_plan.status 为准，会话只存关联 ID 与"已提交"标记。
 */
@Service
public class PlanChatService {

    private static final Logger log = LoggerFactory.getLogger(PlanChatService.class);

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final PlanChatSessionMapper sessionMapper;
    private final PlanChatMessageMapper messageMapper;
    private final StudyPlanMapper planMapper;
    private final ChatCommitService commitService;
    private final ChatConfirmOps confirmOps;
    private final PlanChatGenerateService generateService;
    private final PlanGenerateService planGenerateService;
    private final StageHandlerRegistry handlers;
    private final ChatLlmService llm;
    private final int maxMsgCount;
    private final int maxOpenSessions;

    public PlanChatService(PlanChatSessionMapper sessionMapper,
                           PlanChatMessageMapper messageMapper,
                           StudyPlanMapper planMapper,
                           ChatCommitService commitService,
                           ChatConfirmOps confirmOps,
                           PlanChatGenerateService generateService,
                           PlanGenerateService planGenerateService,
                           StageHandlerRegistry handlers,
                           ChatLlmService llm,
                           @Value("${timeplanner.plan.chat.max-msg-count:30}") int maxMsgCount,
                           @Value("${timeplanner.plan.chat.max-open-sessions:3}") int maxOpenSessions) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.planMapper = planMapper;
        this.commitService = commitService;
        this.confirmOps = confirmOps;
        this.generateService = generateService;
        this.planGenerateService = planGenerateService;
        this.handlers = handlers;
        this.llm = llm;
        this.maxMsgCount = maxMsgCount;
        this.maxOpenSessions = maxOpenSessions;
    }

    /* ------------------------------ 创建 / 读取 ------------------------------ */

    public ChatSessionVO create(Long userId) {
        int open = sessionMapper.countOpen(userId);
        if (open >= maxOpenSessions) {
            List<ChatSessionBrief> list = new ArrayList<>();
            for (PlanChatSession s : sessionMapper.selectOpen(userId)) {
                Map<String, Object> slots = ChatSlotCodec.parse(s.getSlots());
                String title = ChatSlotCodec.title(slots);
                list.add(new ChatSessionBrief(s.getId(),
                        title == null || title.isBlank() ? "对话 #" + s.getId() : title,
                        s.getStage(), s.getStatus()));
            }
            throw new ChatApiException(409,
                    "还有未结束的对话（最多 " + maxOpenSessions + " 个），先继续其中一个或结束掉不需要的", list);
        }

        PlanChatSession session = new PlanChatSession();
        session.setUserId(userId);
        session.setStage(ChatStage.GOAL_TYPE.name());
        session.setSlots(ChatSlotCodec.toJson(ChatSlotCodec.empty()));
        session.setStatus(PlanChatSession.STATUS_OPEN);
        session.setDegraded(0);
        session.setDegradeStreak(0);
        session.setMsgCount(0);
        session.setVersion(1);
        sessionMapper.insert(session);

        PlanChatMessage greeting = new PlanChatMessage();
        greeting.setSessionId(session.getId());
        greeting.setRole(PlanChatMessage.ROLE_AGENT);
        greeting.setContent(StageTexts.GREETING);
        greeting.setStage(ChatStage.GOAL_TYPE.name());
        messageMapper.insert(greeting);

        return snapshot(session);
    }

    public ChatSessionVO get(Long userId, Long sessionId) {
        return snapshot(loadOwned(userId, sessionId));
    }

    /* ------------------------------ 文本轮 ------------------------------ */

    public ChatSessionVO send(Long userId, Long sessionId, ChatSendRequest req) {
        PlanChatSession session = loadOwned(userId, sessionId);
        assertCollecting(session);

        String text = req.getContent().trim();
        ChatStage stage = ChatStage.from(session.getStage());
        int limit = stage == ChatStage.MATERIAL ? ChatSlotCodec.MATERIAL_MAX : ChatViews.TEXT_MAX;
        if (text.length() > limit) {
            throw new ChatApiException(400, "内容过长（本步最多 " + limit + " 字）", snapshot(session));
        }

        // 幂等：同一 clientMsgId 已经落库 → 直接返回当前快照（其中已包含该轮原始回复）
        if (messageMapper.selectByClientMsgId(sessionId, req.getClientMsgId()) != null) {
            return snapshot(session);
        }

        Map<String, Object> slots = ChatSlotCodec.parse(session.getSlots());
        boolean llmAllowed = llm.enabled() && nvl(session.getMsgCount()) < maxMsgCount;
        Turn turn = new Turn(session, slots, text, llmAllowed, ChatDateParser.today());

        handlers.get(stage).handle(turn);
        postProcess(turn, stage);
        PlanChatStateMachine.assertTransit(stage, turn.stage());

        try {
            commitService.commit(session, turn, text, req.getClientMsgId(), true);
        } catch (DuplicateKeyException e) {
            // ③ 处理期间另一请求已提交同一 clientMsgId：转幂等命中路径
            return snapshot(reload(sessionId));
        } catch (ChatApiException e) {
            throw new ChatApiException(e.getStatus(), e.getMessage(), snapshot(reload(sessionId)));
        }
        return snapshot(reload(sessionId));
    }

    /* ------------------------------ 确定性控件轮 ------------------------------ */

    public ChatSessionVO confirm(Long userId, Long sessionId, ChatConfirmRequest req) {
        PlanChatSession session = loadOwned(userId, sessionId);
        assertCollecting(session);

        if (req.getExpectVersion() != null && !req.getExpectVersion().equals(session.getVersion())) {
            throw new ChatApiException(409, "会话已更新，请以最新状态为准", snapshot(session));
        }

        Map<String, Object> slots = ChatSlotCodec.parse(session.getSlots());
        ChatStage start = ChatStage.from(session.getStage());
        Turn turn = new Turn(session, slots, null, false, ChatDateParser.today());

        confirmOps.apply(turn, req.getOpKind(), req.getPayload());
        postProcess(turn, start);
        PlanChatStateMachine.assertTransit(start, turn.stage());

        try {
            commitService.commit(session, turn, null, null, false);
        } catch (ChatApiException e) {
            throw new ChatApiException(e.getStatus(), e.getMessage(), snapshot(reload(sessionId)));
        }
        return snapshot(reload(sessionId));
    }

    /* ------------------------------ 生成 ------------------------------ */

    public ChatSessionVO generate(Long userId, Long sessionId) {
        PlanChatSession session = loadOwned(userId, sessionId);

        PlanChatGenerateService.Outcome outcome = generateService.prepare(userId, sessionId);
        if (outcome.error() != null) {
            throw new ChatApiException(400, outcome.error(), snapshot(reload(sessionId)));
        }
        if (outcome.launch() && outcome.planId() != null) {
            try {
                planGenerateService.generateAsync(outcome.planId());
            } catch (TaskRejectedException e) {
                log.error("[PlanChat] 生成线程池已满，planId={} 置 FAILED", outcome.planId());
                planGenerateService.markFailed(outcome.planId());
            }
        }
        return snapshot(reload(sessionId));
    }

    /* ------------------------------ 关闭 ------------------------------ */

    public ChatSessionVO close(Long userId, Long sessionId) {
        PlanChatSession session = loadOwned(userId, sessionId);
        if (PlanChatSession.STATUS_CLOSED.equals(session.getStatus())) {
            return snapshot(session);
        }
        int rows = sessionMapper.casUpdate(
                session.getId(), session.getVersion(), session.getStage(), session.getSlots(),
                session.getPlanId(), PlanChatSession.STATUS_CLOSED,
                session.getDegraded(), session.getDegradeStreak(), session.getMsgCount());
        if (rows == 0) {
            return snapshot(reload(sessionId));
        }
        return snapshot(reload(sessionId));
    }

    /* ------------------------------ 轮次后处理 ------------------------------ */

    /**
     * ① 降级 streak / degraded；② 从摘要"修改"进来的编辑，补完一项后自动回摘要。
     */
    private void postProcess(Turn turn, ChatStage startStage) {
        turn.applyDegrade();

        if (!ChatSlotCodec.returnSummary(turn.slots()) || turn.jumpSuppressed()
                || turn.stage() == startStage || turn.stage() == ChatStage.SUMMARY_CONFIRM) {
            return;
        }
        turn.stage(ChatStage.SUMMARY_CONFIRM);
        ChatSlotCodec.setReturnSummary(turn.slots(), false);
        List<String> missing = ChatSlotCodec.validateRequiredSlots(turn.slots(), turn.examProfileJson());
        turn.say(StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing)));
    }

    /* ------------------------------ 快照 ------------------------------ */

    private ChatSessionVO snapshot(PlanChatSession session) {
        ChatSessionVO vo = new ChatSessionVO();
        Map<String, Object> slots = ChatSlotCodec.parse(session.getSlots());

        vo.setSessionId(session.getId());
        vo.setStage(session.getStage());
        vo.setStatus(session.getStatus());
        vo.setSlots(ChatSlotCodec.publicView(slots));
        vo.setMsgCount(nvl(session.getMsgCount()));
        vo.setVersion(nvl(session.getVersion()));
        vo.setDegraded(nvl(session.getDegraded()));
        vo.setPendingConfirm(ChatSlotCodec.pending(slots));
        vo.setView(ChatViews.of(ChatStage.from(session.getStage()), slots, session.getExamProfileJson()));

        StudyPlan plan = resolvePlanForView(session);
        vo.setPlanId(plan == null ? session.getPlanId() : plan.getId());
        vo.setPlanStatus(plan == null ? null : plan.getStatus());

        List<ChatMessageVO> messages = new ArrayList<>();
        for (PlanChatMessage m : messageMapper.selectBySession(session.getId())) {
            ChatMessageVO voMsg = new ChatMessageVO();
            voMsg.setId(m.getId());
            voMsg.setRole(m.getRole());
            voMsg.setContent(m.getContent());
            voMsg.setStage(m.getStage());
            voMsg.setMeta(ChatJson.readMap(m.getMeta()));
            voMsg.setCreatedAt(m.getCreatedAt() == null ? null : m.getCreatedAt().format(ISO));
            messages.add(voMsg);
        }
        vo.setMessages(messages);
        return vo;
    }

    /** 展示/恢复路径同样联查实时状态：plan_id 未写回时按唯一锚点反查（崩溃恢复） */
    private StudyPlan resolvePlanForView(PlanChatSession session) {
        if (session.getPlanId() != null) {
            StudyPlan plan = planMapper.selectById(session.getPlanId());
            if (plan != null) {
                return plan;
            }
        }
        return planMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<StudyPlan>()
                .eq("chat_session_id", session.getId()).last("LIMIT 1"));
    }

    /* ------------------------------ 守卫 ------------------------------ */

    private PlanChatSession loadOwned(Long userId, Long sessionId) {
        PlanChatSession session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            throw new ChatApiException(404, "会话不存在或已删除");
        }
        return session;
    }

    private void assertCollecting(PlanChatSession session) {
        if (PlanChatSession.STATUS_CLOSED.equals(session.getStatus())) {
            throw new ChatApiException(409, StageTexts.CLOSED, snapshot(session));
        }
        if (PlanChatSession.STATUS_GENERATING.equals(session.getStatus())) {
            throw new ChatApiException(409, StageTexts.BUSY, snapshot(session));
        }
    }

    private PlanChatSession reload(Long sessionId) {
        PlanChatSession fresh = sessionMapper.selectById(sessionId);
        if (fresh == null) {
            throw new ChatApiException(404, "会话不存在或已删除");
        }
        return fresh;
    }

    private static int nvl(Integer v) {
        return v == null ? 0 : v;
    }
}
