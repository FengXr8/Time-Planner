package com.timeplanner.dto;

import lombok.Data;

/** 计划 vs 实际投入（模块 F 表格） */
@Data
public class StatsPlanActualVO {
    private Long planId;
    private String planTitle;
    private Integer plannedMinutes;
    private Integer actualMinutes;
}
