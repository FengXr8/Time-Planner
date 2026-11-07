package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.stage.ChatStage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态机与状态组合表（《B1 方案》§2.3 / §9）
 */
class PlanChatStateMachineTest {

    private static PlanChatSession session(String status, String stage) {
        PlanChatSession s = new PlanChatSession();
        s.setStatus(status);
        s.setStage(stage);
        return s;
    }

    @Test
    @DisplayName("正向全路径可流转")
    void forwardPath() {
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.IDLE, ChatStage.GOAL_TYPE));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.GOAL_TYPE, ChatStage.GOAL_DETAIL));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.GOAL_DETAIL, ChatStage.SUBJECT_INFER));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.SUBJECT_INFER, ChatStage.SUBJECT_CONFIRM));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.SUBJECT_CONFIRM, ChatStage.DEADLINE));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.DEADLINE, ChatStage.HABIT));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.HABIT, ChatStage.ASSESS));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.ASSESS, ChatStage.MATERIAL));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.MATERIAL, ChatStage.SUMMARY_CONFIRM));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.SUMMARY_CONFIRM, ChatStage.GENERATING));
    }

    @Test
    @DisplayName("同阶段重问与摘要回跳放行")
    void retryAndEdit() {
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.DEADLINE, ChatStage.DEADLINE));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.SUMMARY_CONFIRM, ChatStage.HABIT));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.HABIT, ChatStage.SUMMARY_CONFIRM));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.SUMMARY_CONFIRM, ChatStage.GOAL_TYPE));
    }

    @Test
    @DisplayName("非法跳阶与生成后回退一律拒绝")
    void illegalTransitions() {
        assertFalse(PlanChatStateMachine.canTransit(ChatStage.IDLE, ChatStage.HABIT));
        assertFalse(PlanChatStateMachine.canTransit(ChatStage.GOAL_TYPE, ChatStage.ASSESS));
        assertFalse(PlanChatStateMachine.canTransit(ChatStage.GENERATING, ChatStage.GOAL_TYPE));
        assertFalse(PlanChatStateMachine.canTransit(ChatStage.GENERATING, ChatStage.SUMMARY_CONFIRM));
        assertThrows(ChatApiException.class,
                () -> PlanChatStateMachine.assertTransit(ChatStage.IDLE, ChatStage.HABIT));
    }

    @Test
    @DisplayName("状态组合：OPEN 不得停在 GENERATING；GENERATING 必须停在 GENERATING")
    void legalCombos() {
        assertDoesNotThrow(() -> PlanChatStateMachine.assertLegal(
                session(PlanChatSession.STATUS_OPEN, "SUMMARY_CONFIRM")));
        assertDoesNotThrow(() -> PlanChatStateMachine.assertLegal(
                session(PlanChatSession.STATUS_OPEN, "DEADLINE")));
        assertDoesNotThrow(() -> PlanChatStateMachine.assertLegal(
                session(PlanChatSession.STATUS_GENERATING, "GENERATING")));
        assertDoesNotThrow(() -> PlanChatStateMachine.assertLegal(
                session(PlanChatSession.STATUS_CLOSED, "GENERATING")));

        ChatApiException e1 = assertThrows(ChatApiException.class,
                () -> PlanChatStateMachine.assertLegal(session(PlanChatSession.STATUS_OPEN, "GENERATING")));
        assertEquals(409, e1.getStatus());

        ChatApiException e2 = assertThrows(ChatApiException.class,
                () -> PlanChatStateMachine.assertLegal(session(PlanChatSession.STATUS_GENERATING, "HABIT")));
        assertEquals(409, e2.getStatus());
    }
}
