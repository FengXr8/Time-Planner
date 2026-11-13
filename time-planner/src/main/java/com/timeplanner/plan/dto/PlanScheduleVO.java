package com.timeplanner.plan.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 执行情况排期明细（模块 E，只读）
 * 时间线只含 DISPENSED/DONE；DELAYED/PENDING 单列，避免污染日期分组。
 */
@Data
public class PlanScheduleVO {

    private Long planId;

    /** 计划状态，前端用于区分"尚未下发"与"暂无排期"空态 */
    private String planStatus;

    private LocalDate firstDate;

    private LocalDate lastDate;

    private List<DayGroup> days;

    private List<TaskItem> delayed;

    private List<TaskItem> pending;

    @Data
    public static class DayGroup {
        private LocalDate date;
        private Integer totalMinutes;
        private List<TaskItem> tasks;
    }

    /** 不用 record：MyBatis 注解 SELECT 按 setter 映射，record 会静默映射失败 */
    @Data
    public static class TaskItem {
        private Long planTaskId;
        private String title;
        private String subject;
        /** 任务完成标准，可能为空 */
        private String completionCriteria;
        private Integer estMinutes;
        private Integer priority;
        private String status;
        private LocalDate dispensedDate;
    }
}
