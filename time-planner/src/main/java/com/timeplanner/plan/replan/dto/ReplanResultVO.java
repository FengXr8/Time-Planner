package com.timeplanner.plan.replan.dto;

/** 重排确认结果；重复 requestId 返回同一版本摘要，isNew=false。 */
public record ReplanResultVO(
        int fromVersion,
        int newVersion,
        int doneKeptCount,
        int dispensedCount,
        int cutCount,
        int delayedCount,
        boolean isNew
) {
}
