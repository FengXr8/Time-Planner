package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.stage.ChatStage;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 对话状态机（《B1 方案》§2.3 状态组合表）
 * 只做两件事：① 合法流转判定；② status × stage 组合守卫（非法组合在写入侧拦住）。
 */
public final class PlanChatStateMachine {

    private static final Map<ChatStage, Set<ChatStage>> FORWARD = new EnumMap<>(ChatStage.class);

    static {
        FORWARD.put(ChatStage.IDLE, EnumSet.of(ChatStage.GOAL_TYPE));
        // 用户在第一步就说了完整目标（"考研，华南师大数学"）时允许直接进科目确认
        FORWARD.put(ChatStage.GOAL_TYPE, EnumSet.of(ChatStage.GOAL_DETAIL, ChatStage.SUBJECT_CONFIRM));
        FORWARD.put(ChatStage.GOAL_DETAIL,
                EnumSet.of(ChatStage.EXAM_PROFILE, ChatStage.SUBJECT_INFER, ChatStage.SUBJECT_CONFIRM));
        FORWARD.put(ChatStage.EXAM_PROFILE, EnumSet.of(ChatStage.SUBJECT_CONFIRM));
        FORWARD.put(ChatStage.SUBJECT_INFER, EnumSet.of(ChatStage.SUBJECT_CONFIRM));
        FORWARD.put(ChatStage.SUBJECT_CONFIRM, EnumSet.of(ChatStage.DEADLINE));
        FORWARD.put(ChatStage.DEADLINE, EnumSet.of(ChatStage.HABIT));
        FORWARD.put(ChatStage.HABIT, EnumSet.of(ChatStage.ASSESS));
        // v2：ASSESS 后若该考试配置了诊断模块则进 DIAGNOSIS，否则直跳 MATERIAL（配置为空时等价原流程）
        FORWARD.put(ChatStage.ASSESS, EnumSet.of(ChatStage.DIAGNOSIS, ChatStage.MATERIAL));
        FORWARD.put(ChatStage.DIAGNOSIS, EnumSet.of(ChatStage.MATERIAL));
        FORWARD.put(ChatStage.MATERIAL, EnumSet.of(ChatStage.SUMMARY_CONFIRM));
        FORWARD.put(ChatStage.SUMMARY_CONFIRM, EnumSet.of(ChatStage.GENERATING));
        FORWARD.put(ChatStage.GENERATING, EnumSet.noneOf(ChatStage.class));
    }

    private PlanChatStateMachine() {
    }

    /** 同阶段（重问/校验失败）与 SUMMARY 回跳（逐项"修改"）是例外，一律放行 */
    public static boolean canTransit(ChatStage from, ChatStage to) {
        if (from == null || to == null) {
            return false;
        }
        if (from == to) {
            return true;
        }
        if (from == ChatStage.SUMMARY_CONFIRM && to != ChatStage.GENERATING) {
            return true;
        }
        // 从摘要点「修改」补完一项后回摘要（编辑态的正常回路）
        if (to == ChatStage.SUMMARY_CONFIRM && from != ChatStage.GENERATING) {
            return true;
        }
        return FORWARD.getOrDefault(from, Set.of()).contains(to);
    }

    public static void assertTransit(ChatStage from, ChatStage to) {
        if (!canTransit(from, to)) {
            throw new ChatApiException(409, "不允许的阶段流转：" + from + " → " + to);
        }
    }

    /**
     * status × stage 合法性：
     * OPEN        → stage 不得为 GENERATING
     * GENERATING  → stage 必须为 GENERATING
     * CLOSED      → 任意
     */
    public static void assertLegal(PlanChatSession session) {
        String status = session.getStatus();
        ChatStage stage = ChatStage.from(session.getStage());
        if (PlanChatSession.STATUS_OPEN.equals(status) && stage == ChatStage.GENERATING) {
            throw new ChatApiException(409, "会话状态与阶段不一致（OPEN / GENERATING），请刷新后重试");
        }
        if (PlanChatSession.STATUS_GENERATING.equals(status) && stage != ChatStage.GENERATING) {
            throw new ChatApiException(409, "会话状态与阶段不一致（GENERATING / " + stage + "），请刷新后重试");
        }
    }

    public static boolean isOpen(PlanChatSession session) {
        return PlanChatSession.STATUS_OPEN.equals(session.getStatus());
    }
}
