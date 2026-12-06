package com.timeplanner.plan.dto.suggestion;

/**
 * 意图层任务。taskType 为模块 D v2 新增的结构化字段（INPUT/PRACTICE/RECITE/OUTPUT），
 * 由 LLM 在 EXAM_PLAN v2 模板下按 JSON Schema 输出；RULE 兜底与手工编辑走 5 参构造器置 null。
 */
public record TaskSuggestion(String subject,
                             String title,
                             String completionCriteria,
                             Integer estMinutes,
                             Integer priority,
                             TaskType taskType) {

    /** 兼容构造器：不产出任务类型（null 不参与 §6.2 任务类型分布校验） */
    public TaskSuggestion(String subject, String title, String completionCriteria,
                          Integer estMinutes, Integer priority) {
        this(subject, title, completionCriteria, estMinutes, priority, null);
    }
}
