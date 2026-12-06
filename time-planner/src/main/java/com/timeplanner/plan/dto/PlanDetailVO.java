package com.timeplanner.plan.dto;

import java.util.List;

/**
 * 计划详情：主表信息 + 阶段任务树
 */
public class PlanDetailVO extends PlanVO {

    private String referenceMaterial;
    private List<PhaseVO> phases;

    public String getReferenceMaterial() { return referenceMaterial; }
    public void setReferenceMaterial(String referenceMaterial) { this.referenceMaterial = referenceMaterial; }
    public List<PhaseVO> getPhases() { return phases; }
    public void setPhases(List<PhaseVO> phases) { this.phases = phases; }

    public static class PhaseVO {
        private Long id;
        private Integer seq;
        private String name;
        private String goal;
        private List<TaskVO> tasks;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Integer getSeq() { return seq; }
        public void setSeq(Integer seq) { this.seq = seq; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getGoal() { return goal; }
        public void setGoal(String goal) { this.goal = goal; }
        public List<TaskVO> getTasks() { return tasks; }
        public void setTasks(List<TaskVO> tasks) { this.tasks = tasks; }
    }

    public static class TaskVO {
        private Long id;
        private String subject;
        private String title;
        private String completionCriteria;
        private Integer estMinutes;
        private Integer priority;
        /** 任务类型 INPUT/PRACTICE/RECITE/OUTPUT（可空：RULE 兜底与手工计划） */
        private String taskType;
        private String status;
        private java.time.LocalDateTime completedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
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
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public java.time.LocalDateTime getCompletedAt() { return completedAt; }
        public void setCompletedAt(java.time.LocalDateTime completedAt) { this.completedAt = completedAt; }
    }
}
