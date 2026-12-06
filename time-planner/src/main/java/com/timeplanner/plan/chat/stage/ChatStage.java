package com.timeplanner.plan.chat.stage;

/**
 * 对话收集流阶段（《B1 实现方案》§2；模块 D v2 增补 DIAGNOSIS）
 * 收集期：GOAL_TYPE → GOAL_DETAIL → SUBJECT_INFER（同步瞬时，不落库）→ SUBJECT_CONFIRM
 *        → DEADLINE → HABIT → ASSESS → DIAGNOSIS（v2 诊断自评，配置为空时跳过）→ MATERIAL → SUMMARY_CONFIRM
 * 生成期：GENERATING
 */
public enum ChatStage {

    IDLE,
    GOAL_TYPE,
    GOAL_DETAIL,
    SUBJECT_INFER,
    EXAM_PROFILE,      // 新增：目标大类 → 具体考试 → 考试信息
    SUBJECT_CONFIRM,
    DEADLINE,
    HABIT,
    ASSESS,
    DIAGNOSIS,         // v2 新增：分模块自评（EXAM 专属，exam_type_config.diagnosis_modules 为空时跳过）
    MATERIAL,
    SUMMARY_CONFIRM,
    GENERATING;

    /** 宽松解析：未知/空值一律回落到 IDLE，避免旧数据让会话打不开 */
    public static ChatStage from(String code) {
        if (code == null) {
            return IDLE;
        }
        for (ChatStage s : values()) {
            if (s.name().equalsIgnoreCase(code.trim())) {
                return s;
            }
        }
        return IDLE;
    }

    public boolean isCollecting() {
        return this != GENERATING;
    }
}
