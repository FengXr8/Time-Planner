package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatConfirmRequest;
import com.timeplanner.plan.chat.dto.ChatSendRequest;
import com.timeplanner.plan.chat.dto.ChatSessionVO;
import com.timeplanner.plan.chat.entity.PlanChatMessage;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageHandlerRegistry;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanChatMessageMapper;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanGenerateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 并发与幂等契约（《B1 方案》§4.2 / §4.3 / §9 ChatSessionConcurrencyTest）
 * 只跑内存逻辑，不连数据库：Mapper 全部替身，事务边界由 Spring 代理保证（单测不覆盖代理本身）。
 */
class ChatSessionConcurrencyTest {

    @SuppressWarnings("unchecked")
    private static <T> com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<T> anyPlanWrapper() {
        return (com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<T>)
                any(com.baomidou.mybatisplus.core.conditions.query.QueryWrapper.class);
    }

    private PlanChatSessionMapper sessionMapper;
    private PlanChatMessageMapper messageMapper;
    private StudyPlanMapper planMapper;
    private ChatCommitService commitService;
    private ChatConfirmOps confirmOps;
    private PlanChatGenerateService generateTx;
    private PlanGenerateService planGenerateService;
    private ChatLlmService llm;

    @BeforeEach
    void setUp() {
        sessionMapper = mock(PlanChatSessionMapper.class);
        messageMapper = mock(PlanChatMessageMapper.class);
        planMapper = mock(StudyPlanMapper.class);
        commitService = mock(ChatCommitService.class);
        confirmOps = mock(ChatConfirmOps.class);
        generateTx = mock(PlanChatGenerateService.class);
        planGenerateService = mock(PlanGenerateService.class);
        llm = mock(ChatLlmService.class);
        when(llm.enabled()).thenReturn(false);
        when(messageMapper.selectBySession(anyLong())).thenReturn(List.of());
    }

    /* ------------------------------ 会话编排 ------------------------------ */

    private PlanChatService chatService() {
        StageHandler stub = new StageHandler() {
            @Override
            public ChatStage stage() {
                return ChatStage.GOAL_TYPE;
            }

            @Override
            public void handle(Turn turn) {
                turn.stage(ChatStage.GOAL_DETAIL);
                turn.say("下一步");
            }
        };
        return new PlanChatService(sessionMapper, messageMapper, planMapper, commitService, confirmOps,
                generateTx, planGenerateService, new StageHandlerRegistry(List.of(stub)), llm, 30, 3);
    }

    private static PlanChatSession session(String status, String stage) {
        PlanChatSession s = new PlanChatSession();
        s.setId(1L);
        s.setUserId(2L);
        s.setStatus(status);
        s.setStage(stage);
        s.setSlots(ChatSlotCodec.toJson(ChatSlotCodec.empty()));
        s.setVersion(3);
        s.setMsgCount(1);
        s.setDegraded(0);
        s.setDegradeStreak(0);
        return s;
    }

    @Test
    @DisplayName("clientMsgId 命中：返回当前快照，不再提交（不重复插入）")
    void idempotentReplay() {
        when(sessionMapper.selectById(1L)).thenReturn(session(PlanChatSession.STATUS_OPEN, "GOAL_TYPE"));
        when(messageMapper.selectByClientMsgId(eq(1L), eq("c-1"))).thenReturn(new PlanChatMessage());

        ChatSendRequest req = new ChatSendRequest();
        req.setContent("考研");
        req.setClientMsgId("c-1");

        ChatSessionVO vo = chatService().send(2L, 1L, req);

        assertNotNull(vo);
        assertEquals("GOAL_TYPE", vo.getStage());
        verify(commitService, never()).commit(any(), any(), anyString(), anyString(), eq(true));
    }

    @Test
    @DisplayName("CAS 冲突：整体失败并带快照返回 409，会话不前进")
    void casConflict() {
        when(sessionMapper.selectById(1L)).thenReturn(session(PlanChatSession.STATUS_OPEN, "GOAL_TYPE"));
        when(messageMapper.selectByClientMsgId(anyLong(), anyString())).thenReturn(null);
        org.mockito.Mockito.doThrow(new ChatApiException(409, "会话已更新"))
                .when(commitService).commit(any(), any(), anyString(), anyString(), eq(true));

        ChatSendRequest req = new ChatSendRequest();
        req.setContent("考研");
        req.setClientMsgId("c-2");

        ChatApiException e = assertThrows(ChatApiException.class, () -> chatService().send(2L, 1L, req));
        assertEquals(409, e.getStatus());
        assertNotNull(e.getData(), "409 必须携带快照供前端就地重绘");
    }

    @Test
    @DisplayName("生成中/已结束的会话拒绝新输入（409）")
    void rejectWhenNotCollecting() {
        when(sessionMapper.selectById(1L)).thenReturn(session(PlanChatSession.STATUS_GENERATING, "GENERATING"));
        ChatSendRequest req = new ChatSendRequest();
        req.setContent("再改一下");
        req.setClientMsgId("c-3");

        assertEquals(409, assertThrows(ChatApiException.class,
                () -> chatService().send(2L, 1L, req)).getStatus());
    }

    @Test
    @DisplayName("跨用户访问一律 404")
    void crossUserNotFound() {
        PlanChatSession other = session(PlanChatSession.STATUS_OPEN, "GOAL_TYPE");
        other.setUserId(99L);
        when(sessionMapper.selectById(1L)).thenReturn(other);

        assertEquals(404, assertThrows(ChatApiException.class, () -> chatService().get(2L, 1L)).getStatus());
    }

    @Test
    @DisplayName("confirm：expectVersion 不一致直接 409，不执行任何写入")
    void confirmVersionMismatch() {
        when(sessionMapper.selectById(1L)).thenReturn(session(PlanChatSession.STATUS_OPEN, "SUBJECT_CONFIRM"));

        ChatConfirmRequest req = new ChatConfirmRequest();
        req.setOpKind("SET_SUBJECTS");
        req.setPayload(Map.of("subjects", List.of("英语")));
        req.setExpectVersion(2);

        ChatApiException e = assertThrows(ChatApiException.class,
                () -> chatService().confirm(2L, 1L, req));
        assertEquals(409, e.getStatus());
        verify(commitService, never()).commit(any(), any(), any(), any(), eq(false));
    }

    @Test
    @DisplayName("generate：缺少必填 → 400 且不触发异步生成")
    void generateMissingSlots() {
        when(sessionMapper.selectById(1L)).thenReturn(session(PlanChatSession.STATUS_OPEN, "SUMMARY_CONFIRM"));
        when(generateTx.prepare(2L, 1L))
                .thenReturn(PlanChatGenerateService.Outcome.reject("还差：考试日期，补齐后才能生成。"));

        ChatApiException e = assertThrows(ChatApiException.class, () -> chatService().generate(2L, 1L));
        assertEquals(400, e.getStatus());
        verify(planGenerateService, never()).generateAsync(anyLong());
    }

    @Test
    @DisplayName("generate：唯一授权者才触发异步生成")
    void generateLaunchOnce() {
        when(sessionMapper.selectById(1L)).thenReturn(session(PlanChatSession.STATUS_OPEN, "SUMMARY_CONFIRM"));
        when(generateTx.prepare(2L, 1L)).thenReturn(PlanChatGenerateService.Outcome.launch(9L));

        chatService().generate(2L, 1L);

        verify(planGenerateService).generateAsync(9L);
    }

    /* ------------------------------ 生成分支矩阵 ------------------------------ */

    private PlanChatGenerateService generateService() {
        return new PlanChatGenerateService(sessionMapper, messageMapper, planMapper, 20);
    }

    private static Map<String, Object> completeSlots(LocalDate deadline) {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "EXAM", "升学考试");
        ChatSlotCodec.putTitle(slots, "考研 · 学科教学");
        ChatSlotCodec.putSubjects(slots, List.of("英语", "数学"));
        ChatSlotCodec.putDeadline(slots, deadline);
        ChatSlotCodec.putWeeklyHours(slots, new BigDecimal("14"));
        ChatSlotCodec.putBaseLevel(slots, "BASIC");
        return slots;
    }

    private static StudyPlan plan(String status, Long leaseMinutesFromNow, int attempt) {
        StudyPlan p = new StudyPlan();
        p.setId(9L);
        p.setUserId(2L);
        p.setStatus(status);
        p.setGenerationAttempt(attempt);
        p.setGenerationLeaseUntil(leaseMinutesFromNow == null
                ? null : LocalDateTime.now().plusMinutes(leaseMinutesFromNow));
        return p;
    }

    private PlanChatSession generatingSession(Map<String, Object> slots) {
        PlanChatSession s = session(PlanChatSession.STATUS_GENERATING, "GENERATING");
        s.setSlots(ChatSlotCodec.toJson(slots));
        s.setPlanId(9L);
        return s;
    }

    @Test
    @DisplayName("① 租约内：视为生成中，不重启、不重复执行")
    void leaseAlive() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(generatingSession(slots));
        when(planMapper.selectById(9L)).thenReturn(plan(StudyPlan.STATUS_GENERATING, 10L, 1));

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertFalse(out.launch());
        verify(planMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("② 租约过期且 attempt CAS 抢到：唯一重启者触发一次")
    void leaseExpiredTakeover() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(generatingSession(slots));
        when(planMapper.selectById(9L)).thenReturn(plan(StudyPlan.STATUS_GENERATING, -1L, 2));
        when(planMapper.update(any(), any())).thenReturn(1);
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertTrue(out.launch());
        assertEquals(Long.valueOf(9L), out.planId());
    }

    @Test
    @DisplayName("③ 租约过期但 attempt CAS 输了：不触发（并发接管只有一个赢家）")
    void leaseExpiredTakeoverLost() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(generatingSession(slots));
        when(planMapper.selectById(9L)).thenReturn(plan(StudyPlan.STATUS_GENERATING, -1L, 2));
        when(planMapper.update(any(), any())).thenReturn(0);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertFalse(out.launch());
    }

    @Test
    @DisplayName("④ FAILED：条件更新成功才重试同一 planId")
    void failedRetry() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        PlanChatSession s = generatingSession(slots);
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(s);
        when(planMapper.selectById(9L)).thenReturn(plan(StudyPlan.STATUS_FAILED, null, 1));
        when(planMapper.update(any(), any())).thenReturn(1);
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertTrue(out.launch());
        assertEquals(Long.valueOf(9L), out.planId());
    }

    @Test
    @DisplayName("⑤ FAILED 但条件更新被并发抢先：返回快照，不重复触发")
    void failedRetryLost() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(generatingSession(slots));
        when(planMapper.selectById(9L)).thenReturn(plan(StudyPlan.STATUS_FAILED, null, 1));
        when(planMapper.update(any(), any())).thenReturn(0);

        assertFalse(generateService().prepare(2L, 1L).launch());
    }

    @Test
    @DisplayName("⑥ DRAFT 终态：幂等返回，不重跑生成")
    void draftIdempotent() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(generatingSession(slots));
        when(planMapper.selectById(9L)).thenReturn(plan(StudyPlan.STATUS_DRAFT, null, 1));

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertFalse(out.launch());
        assertEquals(Long.valueOf(9L), out.planId());
        verify(planMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("⑦ 缺槽位：400 语义，且不插入计划")
    void missingSlotsRejected() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "EXAM", "升学考试");
        PlanChatSession s = session(PlanChatSession.STATUS_OPEN, "SUMMARY_CONFIRM");
        s.setSlots(ChatSlotCodec.toJson(slots));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(s);
        when(planMapper.selectOne(anyPlanWrapper())).thenReturn(null);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertNotNull(out.error());
        assertTrue(out.error().contains("还差"));
        verify(planMapper, never()).insert(any(StudyPlan.class));
    }

    @Test
    @DisplayName("⑧ 日期在填完后过期：回跳 DEADLINE，拒绝生成")
    void deadlineExpired() {
        Map<String, Object> slots = completeSlots(LocalDate.now().minusDays(1));
        PlanChatSession s = session(PlanChatSession.STATUS_OPEN, "SUMMARY_CONFIRM");
        s.setSlots(ChatSlotCodec.toJson(slots));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(s);
        when(planMapper.selectOne(anyPlanWrapper())).thenReturn(null);
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertEquals("填写时用的考试日期已经过去了，请重新给一个晚于今天的日期。", out.error());
        verify(planMapper, never()).insert(any(StudyPlan.class));
        verify(sessionMapper).casUpdate(eq(1L), eq(3), eq("DEADLINE"), anyString(), any(), eq("OPEN"),
                anyInt(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("⑨ 新建计划：带 chat_session_id + attempt=1 + 租约，并写回 plan_id")
    void createThenLink() {
        Map<String, Object> slots = completeSlots(LocalDate.now().plusDays(60));
        PlanChatSession s = session(PlanChatSession.STATUS_OPEN, "SUMMARY_CONFIRM");
        s.setSlots(ChatSlotCodec.toJson(slots));
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(s);
        when(planMapper.selectOne(anyPlanWrapper())).thenReturn(null);
        when(planMapper.insert(any(StudyPlan.class))).thenAnswer(inv -> {
            StudyPlan p = inv.getArgument(0);
            p.setId(11L);
            return 1;
        });
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertTrue(out.launch());
        assertEquals(Long.valueOf(11L), out.planId());
        verify(planMapper).insert(org.mockito.ArgumentMatchers.<StudyPlan>argThat(p ->
                Long.valueOf(1L).equals(p.getChatSessionId())
                        && Integer.valueOf(1).equals(p.getGenerationAttempt())
                        && p.getGenerationLeaseUntil() != null
                        && StudyPlan.STATUS_GENERATING.equals(p.getStatus())));
        verify(sessionMapper).casUpdate(eq(1L), eq(3), eq("GENERATING"), anyString(), eq(11L),
                eq("GENERATING"), anyInt(), anyInt(), anyInt());
    }
}
