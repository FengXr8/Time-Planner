package com.timeplanner.plan.dispatch.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 计划确认下发结果（模块 E）
 */
public record DispatchResultVO(
        boolean isNew,             // false = 重复确认，未产生新数据
        int dispensedCount,        // 新学任务已排入数
        int reviewCount,           // 复习任务生成数
        int delayedCount,          // 装不进截止日的任务数
        int soloCount,             // 靠"空日独占"排入的任务数
        String capacityWarning,    // 容量不足告警
        LocalDate firstDate,       // 最早排入日期
        LocalDate lastDate,        // 最晚排入日期
        List<DelayedTaskVO> delayedTasks) {
}
