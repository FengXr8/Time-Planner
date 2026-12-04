package com.timeplanner.plan.dto;

import com.timeplanner.plan.entity.StudyPlan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 计划列表项 / 详情公共字段
 */
public class PlanVO {

    private Long id;
    private String title;
    private String goalType;
    private Long categoryId;
    private LocalDate deadline;
    private BigDecimal weeklyHours;
    private BigDecimal weekendHours;
    private String baseLevel;
    private List<String> subjects;
    private String status;
    private String generator;
    private String createMode;
    private Integer currentVersion;
    private LocalDateTime createdAt;
    private Boolean llmEnabled;   // 系统是否配置为 LLM 模式：true=在线(降级时显警告)，false=离线(中性提示)

    public static PlanVO from(StudyPlan p) {
        PlanVO vo = new PlanVO();
        vo.setId(p.getId());
        vo.setTitle(p.getTitle());
        vo.setGoalType(p.getGoalType());
        vo.setCategoryId(p.getCategoryId());
        vo.setDeadline(p.getDeadline());
        vo.setWeeklyHours(p.getWeeklyHours());
        vo.setWeekendHours(p.getWeekendHours());
        vo.setBaseLevel(p.getBaseLevel());
        vo.setSubjects(p.getSubjects());
        vo.setStatus(p.getStatus());
        vo.setGenerator(p.getGenerator());
        vo.setCreateMode(p.getCreateMode());
        vo.setCurrentVersion(p.getCurrentVersion());
        vo.setCreatedAt(p.getCreatedAt());
        return vo;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getGoalType() { return goalType; }
    public void setGoalType(String goalType) { this.goalType = goalType; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public LocalDate getDeadline() { return deadline; }
    public void setDeadline(LocalDate deadline) { this.deadline = deadline; }
    public BigDecimal getWeeklyHours() { return weeklyHours; }
    public void setWeeklyHours(BigDecimal weeklyHours) { this.weeklyHours = weeklyHours; }
    public BigDecimal getWeekendHours() { return weekendHours; }
    public void setWeekendHours(BigDecimal weekendHours) { this.weekendHours = weekendHours; }
    public String getBaseLevel() { return baseLevel; }
    public void setBaseLevel(String baseLevel) { this.baseLevel = baseLevel; }
    public List<String> getSubjects() { return subjects; }
    public void setSubjects(List<String> subjects) { this.subjects = subjects; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getGenerator() { return generator; }
    public void setGenerator(String generator) { this.generator = generator; }
    public String getCreateMode() { return createMode; }
    public void setCreateMode(String createMode) { this.createMode = createMode; }
    public Integer getCurrentVersion() { return currentVersion; }
    public void setCurrentVersion(Integer currentVersion) { this.currentVersion = currentVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public Boolean getLlmEnabled() { return llmEnabled; }
    public void setLlmEnabled(Boolean llmEnabled) { this.llmEnabled = llmEnabled; }
}
