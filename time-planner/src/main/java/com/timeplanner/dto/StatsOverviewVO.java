package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;

/** 模块 F 总览卡片 */
@Data
public class StatsOverviewVO {
    private LocalDate start;
    private LocalDate end;
    /** 区间自然日数 */
    private Integer rangeDays;
    /** 区间总投入分钟 */
    private Integer totalMinutes;
    /** 有投入记录的天数 */
    private Integer recordDays;
    /** 日均投入（总分钟 / 区间自然日数） */
    private Integer avgMinutesPerDay;
    /** 区间内最大连续成功天数 */
    private Integer maxStreak;
}
