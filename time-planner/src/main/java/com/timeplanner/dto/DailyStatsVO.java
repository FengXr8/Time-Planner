package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 每日清单统计视图
 * - todayStats：当日快照（当天尚未完成时 success=false，但不代表断签）
 * - currentStreak：展示用连续天数；今天已达标则含今天，否则为截至昨天
 */
@Data
public class DailyStatsVO {

    private LocalDate date;
    private DailyDayStatVO todayStats;
    private Integer currentStreak;
    /** 近 7 天快照，按日期升序 */
    private List<DailyDayStatVO> history;
}
