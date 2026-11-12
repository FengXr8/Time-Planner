package com.timeplanner.plan.dispatch.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 下发预览（只算不写）：确认前暴露负荷与延期风险。
 *
 * 周为派生分组（前端热力条按周折叠），日为最小粒度。
 */
public record DispatchPreviewVO(
        int capPerDay,               // 代表日容量（分钟，周中日）
        int budgetPerDay,            // 新学任务预算 = capPerDay × new-task-ratio
        int weekdayCapMinutes,       // 周中单日容量（封顶后）
        int weekendCapMinutes,       // 周末单日容量（封顶后）
        int totalNeededMinutes,      // 任务总需时长
        int totalAvailableMinutes,   // 截止日前总可用容量（逐日封顶后求和）
        List<WeekConflict> weekConflicts, // 逐周负荷 vs 容量冲突
        List<WeekLoad> weeks,        // 按 ISO 周分组
        List<DayLoad> days,          // 天级明细（热力条）
        int predictedDelayedCount,   // 预判延期任务数
        int predictedSoloCount,      // 预判空日独占任务数
        List<DelayedTaskVO> predictedDelayedTasks,
        boolean overDeadline,        // 任务总时长 > 截止日前总容量
        String capacityWarning
) {

    public record WeekLoad(int weekIndex, LocalDate startDate, LocalDate endDate,
                           int totalMinutes, int capMinutes, int taskCount) {
    }

    public record DayLoad(LocalDate date, int estMinutes, int capMinutes,
                          int taskCount, double loadRatio) {
    }

    /** 逐周冲突：当周总需 > 当周总容量时 overCap=true，并给出超出分钟数 */
    public record WeekConflict(int weekIndex, LocalDate startDate, LocalDate endDate,
                               int loadMinutes, int capMinutes, int overMinutes, boolean overCap) {
    }
}
