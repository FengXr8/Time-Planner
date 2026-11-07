package com.timeplanner.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 打卡完成率快照（模块 F 柱状图，口径与 CheckinStatService 一致） */
@Data
public class StatsCompletionVO {
    private LocalDate date;
    private Integer total;
    private Integer done;
    private Integer skipped;
    private BigDecimal completionRate;
    /** 当日是否达标：1 是 0 否 */
    private Integer success;
    private Integer streak;
}
