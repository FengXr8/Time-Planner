package com.timeplanner.plan.replan.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 14 天执行摘要（重排预览顶部数据口径，方案 §4）
 *
 * 统计窗口 [今天-13天, 今天]，数据不足时如实展示样本天数（sampleDays=窗口自然日数）。
 * 分母为 0 时 completionRate 为 null，前端显示「暂无到期任务」而非 0%。
 */
public record ReplanStatsVO(
        LocalDate windowStart,
        LocalDate windowEnd,
        int sampleDays,            // 窗口自然日数（today - windowStart + 1，上限 14）
        int recordDays,            // 有学习记录的自然日数
        int dueCount,              // 到期任务数（窗口内非 ARCHIVED/CUT 的计划任务，含逾期未完成）
        int doneCount,             // 完成数（上述任务中 status=DONE）
        BigDecimal completionRate, // 完成率（百分比 0-100，分母为 0 时 null）
        int delayedCount,          // 延期数（当前版本 DELAYED + 排期早于今天且未完成，按任务去重）
        int actualDailyMinutes     // 实际日均学习分钟（窗口内学习分钟合计 / 记录天数；记录天数为 0 时 0）
) {
}
