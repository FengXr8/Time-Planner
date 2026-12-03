package com.timeplanner.plan.dispatch.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 计划进度统计（模块 E，模块 F 前置数据源）
 * completionRate 为百分比 0-100，保留 2 位小数（与 checkin_stat 口径一致）
 * nextTaskTitle：下一项未完成任务标题；无未来未完成任务时为「已全部完成/待下发」，无任务时为 null
 */
public record PlanProgressVO(
        int totalTasks,
        int dispensedCount,
        int doneCount,
        int delayedCount,
        int pendingCount,
        BigDecimal completionRate,
        LocalDate firstDate,
        LocalDate lastDate,
        String nextTaskTitle) {
}
