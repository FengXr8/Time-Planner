package com.timeplanner.plan.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 手动清单计划的增量改树请求：
 *  - phases 中带 id 的项 = 更新文字列；不带 id = 新增
 *  - 内嵌 tasks 同理：带 id 更新，不带 id 新增
 *  - 删除只走 removePhaseIds / removeTaskIds（已完成任务不可删）
 * 未被 phases 提到的既有阶段/任务保持不变。
 */
public class ManualTreeUpdateRequest {

    private List<@Valid Phase> phases;

    /** 要删除的阶段（其下不得存在已完成任务） */
    private List<Long> removePhaseIds;

    /** 要删除的任务（仅允许 status=PENDING） */
    private List<Long> removeTaskIds;

    public List<Phase> getPhases() { return phases; }
    public void setPhases(List<Phase> phases) { this.phases = phases; }
    public List<Long> getRemovePhaseIds() { return removePhaseIds; }
    public void setRemovePhaseIds(List<Long> removePhaseIds) { this.removePhaseIds = removePhaseIds; }
    public List<Long> getRemoveTaskIds() { return removeTaskIds; }
    public void setRemoveTaskIds(List<Long> removeTaskIds) { this.removeTaskIds = removeTaskIds; }

    public static class Phase {
        /** 有值=更新该阶段，无值=新增 */
        private Long id;
        @NotBlank(message = "阶段名不能为空")
        @Size(max = 100, message = "阶段名最长 100 字")
        private String name;
        @Size(max = 500, message = "阶段目标最长 500 字")
        private String goal;
        /** 可空：null=不动该阶段下的任务 */
        private List<@Valid Task> tasks;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getGoal() { return goal; }
        public void setGoal(String goal) { this.goal = goal; }
        public List<Task> getTasks() { return tasks; }
        public void setTasks(List<Task> tasks) { this.tasks = tasks; }
    }

    public static class Task {
        /** 有值=更新该任务，无值=新增 */
        private Long id;
        @NotBlank(message = "任务标题不能为空")
        @Size(max = 200, message = "任务标题最长 200 字")
        private String title;
        @Size(max = 50, message = "科目最长 50 字")
        private String subject;
        @Size(max = 500, message = "完成标准最长 500 字")
        private String completionCriteria;
        /** 可空：更新时为空表示保持原时长 */
        private Integer estMinutes;
        private Integer priority;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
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
