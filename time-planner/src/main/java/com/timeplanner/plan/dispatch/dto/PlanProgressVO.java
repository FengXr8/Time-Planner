package com.timeplanner.plan.dispatch.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 计划进度统计（模块 E，模块 F 前置数据源）
 * completionRate 为百分比 0-100，保留 2 位小数（与 checkin_stat 口径一致）
 *
 * dispensedCount = newDispensedCount + reviewDispensedCount（含复习，与 completionRate 同口径），
 * 拆分字段用于和下发结果页的「新知排入 / 复习生成」对账。
 */
public record PlanProgressVO(
        int totalTasks,
        int reviewTaskCount,
        int dispensedCount,
        int newDispensedCount,
        int reviewDispensedCount,
        int doneCount,
        int delayedCount,
        int pendingCount,
        BigDecimal completionRate,
        LocalDate firstDate,
        LocalDate lastDate) {
}
