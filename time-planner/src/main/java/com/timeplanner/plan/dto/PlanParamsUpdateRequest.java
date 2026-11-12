package com.timeplanner.plan.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 已确认/已暂停计划的参数调整请求（模块 E，R3）
 *
 * DRAFT 走全量替换接口 PUT /api/plans/{id}，本请求只用于下发后的截止日/每周投入调整，
 * 不触发重排（重排另走 POST /api/plans/{id}/redispatch）。
 */
public class PlanParamsUpdateRequest {

    /** 截止日期：必须晚于今天（与创建接口口径一致） */
    @Future(message = "截止日期必须晚于今天")
    private LocalDate deadline;

    @DecimalMin(value = "0.5", message = "每周投入至少 0.5 小时")
    @DecimalMax(value = "70", message = "每周投入不超过 70 小时")
    private BigDecimal weeklyHours;

    @DecimalMin(value = "0", message = "周末投入不能为负")
    @DecimalMax(value = "70", message = "周末投入不超过 70 小时")
    private BigDecimal weekendHours;

    public LocalDate getDeadline() { return deadline; }
    public void setDeadline(LocalDate deadline) { this.deadline = deadline; }
    public BigDecimal getWeeklyHours() { return weeklyHours; }
    public void setWeeklyHours(BigDecimal weeklyHours) { this.weeklyHours = weeklyHours; }
    public BigDecimal getWeekendHours() { return weekendHours; }
    public void setWeekendHours(BigDecimal weekendHours) { this.weekendHours = weekendHours; }
}
