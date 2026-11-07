package com.timeplanner.plan.replan.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 版本时间线条目（GET /api/plans/{id}/versions 返回）
 *
 * 版本从 plan_task/plan_phase 按 version 派生（不新增版本主表）；
 * replanLog 为可空：首次确认（version=1）无 replan_log，后续重排版本才有。
 */
public record ReplanVersionVO(
        int version,
        LocalDateTime createdAt,    // 该版本最早 plan_task.created_at
        int taskCount,              // 该版本任务总数（不含 ARCHIVED 之外全部计入，含 DONE/CUT/DELAYED）
        int doneCount,              // 该版本已完成数
        boolean isCurrent,          // 是否等于 study_plan.current_version
        ReplanLogBrief replanLog    // 可空：首次确认无重排留档
) {

    /** replan_log 摘要（时间线展示用，不含 cut_taskIds 明细） */
    public record ReplanLogBrief(
            Integer fromVersion,
            Integer toVersion,
            Integer windowDays,
            BigDecimal completionRate,
            Integer delayedCount,
            Integer actualDailyMinutes,
            LocalDateTime createdAt
    ) {
    }
}
