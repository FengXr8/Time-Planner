package com.timeplanner.plan.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 手动清单计划创建请求：用户手填目标标题 + 考试/截止日期，
 * 自由填写阶段（如"基础巩固期"）与阶段内任务。
 *
 * 与 PlanCreateRequest 刻意分离：后者 @NotNull 的 weeklyHours / baseLevel / subjects
 * 以及 30~180 分钟时长校验会挡住手动场景，这里全部放开为可选。
 * 创建后直接落 DRAFT，不生成任何 daily_task。
 */
public class ManualPlanCreateRequest {

    @NotBlank(message = "目标标题不能为空")
    @Size(max = 100, message = "目标标题最长 100 字")
    private String title;

    @NotNull(message = "考试/截止日期不能为空")
    private LocalDate deadline;

    /** EXAM / SKILL，可空，默认 EXAM */
    @Pattern(regexp = "EXAM|SKILL", message = "目标类型仅支持 EXAM/SKILL")
    private String goalType = "EXAM";

    /** 关联时间分类（可空） */
    private Long categoryId;

    /** 阶段列表：可空、可空数组（先建计划后补阶段） */
    private List<@Valid Phase> phases;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public LocalDate getDeadline() { return deadline; }
    public void setDeadline(LocalDate deadline) { this.deadline = deadline; }
    public String getGoalType() { return goalType; }
    public void setGoalType(String goalType) { this.goalType = goalType; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public List<Phase> getPhases() { return phases; }
    public void setPhases(List<Phase> phases) { this.phases = phases; }

    public static class Phase {
        @NotBlank(message = "阶段名不能为空")
        @Size(max = 100, message = "阶段名最长 100 字")
        private String name;
        @Size(max = 500, message = "阶段目标最长 500 字")
        private String goal;
        private List<@Valid Task> tasks;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getGoal() { return goal; }
        public void setGoal(String goal) { this.goal = goal; }
        public List<Task> getTasks() { return tasks; }
        public void setTasks(List<Task> tasks) { this.tasks = tasks; }
    }

    public static class Task {
        @NotBlank(message = "任务标题不能为空")
        @Size(max = 200, message = "任务标题最长 200 字")
        private String title;
        @Size(max = 50, message = "科目最长 50 字")
        private String subject;
        @Size(max = 500, message = "完成标准最长 500 字")
        private String completionCriteria;
        /** 预估时长（分钟），可空默认 60，手动场景允许 1~480 */
        @Min(value = 1, message = "任务时长 1~480 分钟")
        @Max(value = 480, message = "任务时长 1~480 分钟")
        private Integer estMinutes = 60;
        @Min(value = 1, message = "优先级取值 1~3")
        @Max(value = 3, message = "优先级取值 1~3")
        private Integer priority;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getCompletionCriteria() { return completionCriteria; }
        public void setCompletionCriteria(String completionCriteria) { this.completionCriteria = completionCriteria; }
        public Integer getEstMinutes() { return estMinutes; }
        public void setEstMinutes(Integer estMinutes) { this.estMinutes = estMinutes; }
        public Integer getPriority() { return priority; }
        public void setPriority(Integer priority) { this.priority = priority; }
    }
}
