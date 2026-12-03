package com.timeplanner.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 打卡热力日历月度视图
 * - days：当月有任务的日子（来自 checkin_stat 快照），档位由后端统一计算
 * - summary：本月打卡天数 / 全历史最长连续 / 全历史累计时长
 */
@Data
public class CheckinMonthSummaryVO {

    /** 月份 yyyy-MM */
    private String month;

    /** 当月有任务的日期（升序）；无任务的日期不出现 */
    private List<DaySummary> days;

    private Summary summary;

    @Data
    public static class DaySummary {
        private LocalDate date;
        private Integer totalCount;
        private Integer doneCount;
        /** 完成率百分比 0-100 */
        private BigDecimal completionRate;
        /** 热力档位：0-未打卡 1-少量 2-一般 3-很棒 */
        private Integer level;
    }

    @Data
    public static class Summary {
        /** 本月 done_count > 0 的天数 */
        private Integer checkinDays;
        /** 全历史最大连续成功天数 */
        private Integer longestStreak;
        /** 全历史 time_block 时长合计（分钟） */
        private Integer totalMinutes;
    }
}
