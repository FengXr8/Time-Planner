package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;

/** 按日投入趋势（模块 F 折线图） */
@Data
public class StatsDailyTrendVO {
    private LocalDate date;
    private Integer minutes;
    private Integer blockCount;
}
