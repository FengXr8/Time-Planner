package com.timeplanner.plan.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 创建学习计划请求（目标四元组：类型/截止/周时/基础 + 科目 + 参考资料）
 */
public class PlanCreateRequest {

    @NotBlank(message = "目标标题不能为空")
    @Size(max = 100, message = "目标标题最长 100 字")
    private String title;

    @NotNull(message = "目标类型不能为空")
    @Pattern(regexp = "EXAM|SKILL", message = "目标类型仅支持 EXAM/SKILL")
    private String goalType;

    /** 关联时间分类（可空，统计聚合用） */
    private Long categoryId;

    @NotNull(message = "截止日期不能为空")
    @Future(message = "截止日期必须是未来日期")
    private LocalDate deadline;

    @NotNull(message = "每周可投入小时数不能为空")
    @DecimalMin(value = "0.5", message = "每周至少 0.5 小时")
    @DecimalMax(value = "70", message = "每周最多 70 小时")
    private BigDecimal weeklyHours;

    /**
     * 周末可投入小时数（可空）。
     * null=沿用 7 日均摊，0=周末不学习，>0=周末/周中拆分。
     * 服务层校验 weekendHours ≤ weeklyHours。
     */
    @DecimalMin(value = "0", message = "周末投入不能为负")
    @DecimalMax(value = "70", message = "周末投入最多 70 小时")
    private BigDecimal weekendHours;

    @NotNull(message = "基础水平不能为空")
    @Pattern(regexp = "ZERO|BASIC|INTERMEDIATE|ADVANCED", message = "基础水平仅支持 ZERO/BASIC/INTERMEDIATE/ADVANCED")
    private String baseLevel = "BASIC";

    @NotEmpty(message = "至少填写 1 个科目/技能项")
    private List<@NotBlank @Size(max = 50) String> subjects;

    @Size(max = 5000, message = "参考资料最长 5000 字")
    private String referenceMaterial;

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
    public String getReferenceMaterial() { return referenceMaterial; }
    public void setReferenceMaterial(String referenceMaterial) { this.referenceMaterial = referenceMaterial; }
}
