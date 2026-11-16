package com.timeplanner.plan.chat.enums;

import com.timeplanner.plan.chat.ChatApiException;

/**
 * 对话层目标大类。
 * 新值：POSTGRAD / CIVIL / CERT / OTHER。
 * 旧值 EXAM / SKILL 只允许读取兼容，不再新写入。
 */
public enum GoalType {

    POSTGRAD("POSTGRAD", "考研"),
    CIVIL("CIVIL", "考公"),
    CERT("CERT", "资格证书"),
    OTHER("OTHER", "其他学习目标"),

    /** 旧值：仅读取兼容，禁止新写入 */
    EXAM("EXAM", "升学考试"),
    SKILL("SKILL", "技能学习");

    private final String code;
    private final String label;

    GoalType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** 是否走 EXAM_PROFILE 阶段 */
    public boolean isExamBranch() {
        return this == POSTGRAD || this == CIVIL || this == CERT;
    }

    /** 是否是用户可新选的四类（旧值不可再选） */
    public boolean isNewChoice() {
        return this == POSTGRAD || this == CIVIL || this == CERT || this == OTHER;
    }

    /**
     * 对话分流类型 → 生成器场景。唯一合法转换点。
     * 注意：study_plan.goal_type 仍只落 EXAM / SKILL。
     */
    public String toPlanGoalType() {
        return switch (this) {
            case POSTGRAD, CIVIL, CERT, EXAM -> "EXAM";
            case OTHER, SKILL -> "SKILL";
        };
    }

    /** 未知/空值拒绝：不猜测、不默认 */
    public static GoalType parse(String code) {
        GoalType type = parseOrNull(code);
        if (type == null) {
            throw new ChatApiException(400, "目标类型取值不正确，请重新选择");
        }
        return type;
    }

    /** 宽松解析（读取旧数据/容错用），未知值返回 null */
    public static GoalType parseOrNull(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String value = code.trim();
        for (GoalType type : values()) {
            if (type.code.equalsIgnoreCase(value)) {
                return type;
            }
        }
        return null;
    }
}
