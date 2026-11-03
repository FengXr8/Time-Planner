package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 打卡月历页数据：当月任务明细（非聚合值）
 * 月历网格、逐行视图、行尾统计均由前端从同一份数据派生
 */
@Data
public class DailyCalendarVO {

    /** 月份 yyyy-MM */
    private String month;

    /** 当月有任务的日期（升序），无任务的日期不出现在列表中 */
    private List<DayTasks> days;

    @Data
    public static class DayTasks {
        private LocalDate date;
        private List<DailyTaskVO> tasks;
    }
}
