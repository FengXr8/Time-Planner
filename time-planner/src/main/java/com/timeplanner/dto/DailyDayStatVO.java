package com.timeplanner.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 单日统计快照
 */
@Data
public class DailyDayStatVO {

    private LocalDate date;
    private Integer total;
    private Integer done;
    private Integer skipped;
    /** 完成率百分比 0-100 */
    private BigDecimal completionRate;
    /** 当日是否达标（全部完成 或 完成率 ≥ 80%） */
    private Boolean success;
}
