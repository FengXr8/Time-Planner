package com.timeplanner.plan.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DRAFT 状态全量替换编辑请求：防空树（≥1 阶段且每阶段 ≥1 任务，由 @NotEmpty 保证）
 * deadline / weeklyHours 为可选字段：传入时同步更新计划主表（模块 E 联调补充）
 */
public class PlanTreeUpdateRequest {

    @NotEmpty(message = "计划至少包含 1 个阶段")
    private List<@Valid Phase> phases;

    /** 截止日期：必须晚于今天（与创建接口口径一致） */
    @Future(message = "截止日期必须晚于今天")
    private LocalDate deadline;

    @DecimalMin(value = "0.5", message = "每周投入至少 0.5 小时")
    @DecimalMax(value = "70", message = "每周投入不超过 70 小时")
    private BigDecimal weeklyHours;

    @DecimalMin(value = "0", message = "周末投入不能为负")
    @DecimalMax(value = "70", message = "周末投入不超过 70 小时")
    private BigDecimal weekendHours;

    public List<Phase> getPhases() { return phases; }
    public void setPhases(List<Phase> phases) { this.phases = phases; }
    public LocalDate getDeadline() { return deadline; }
    public void setDeadline(LocalDate deadline) { this.deadline = deadline; }
    public BigDecimal getWeeklyHours() { return weeklyHours; }
    public void setWeeklyHours(BigDecimal weeklyHours) { this.weeklyHours = weeklyHours; }
    public BigDecimal getWeekendHours() { return weekendHours; }
    public void setWeekendHours(BigDecimal weekendHours) { this.weekendHours = weekendHours; }

    public static class Phase {
        @NotBlank(message = "阶段名不能为空")
        @Size(max = 100)
        private String name;
        @Size(max = 500)
        private String goal;
        @NotEmpty(message = "每个阶段至少包含 1 个任务")
        private List<@Valid Task> tasks;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getGoal() { return goal; }
        public void setGoal(String goal) { this.goal = goal; }
        public List<Task> getTasks() { return tasks; }
        public void setTasks(List<Task> tasks) { this.tasks = tasks; }
    }

    public static class Task {
        @Size(max = 50)
        private String subject;
        @NotBlank(message = "任务标题不能为空")
        @Size(max = 200)
        private String title;
        @Size(max = 500, message = "完成标准最长 500 字")
        private String completionCriteria;
        @NotNull(message = "预估时长不能为空")
        @Min(value = 30, message = "单任务时长 30~180 分钟")
        @Max(value = 180, message = "单任务时长 30~180 分钟")
        private Integer estMinutes;
        @NotNull(message = "优先级不能为空")
        @Min(value = 1, message = "优先级取值 1~3")
        @Max(value = 3, message = "优先级取值 1~3")
        private Integer priority;
        /** 任务类型 INPUT/PRACTICE/RECITE/OUTPUT；null 或无法识别 = 未标注（不参与 L2 校验） */
        @Size(max = 16, message = "任务类型不合法")
        private String taskType;

        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getCompletionCriteria() { return completionCriteria; }
        public void setCompletionCriteria(String completionCriteria) { this.completionCriteria = completionCriteria; }
        public Integer getEstMinutes() { return estMinutes; }
        public void setEstMinutes(Integer estMinutes) { this.estMinutes = estMinutes; }
        public Integer getPriority() { return priority; }
        public void setPriority(Integer priority) { this.priority = priority; }
        public String getTaskType() { return taskType; }
        public void setTaskType(String taskType) { this.taskType = taskType; }
    }
}
