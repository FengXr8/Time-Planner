package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 每日任务视图
 */
@Data
public class DailyTaskVO {

    private Long id;
    private LocalDate taskDate;
    private String title;
    private String source;
    private Long planTaskId;
    private Integer estMinutes;
    private Integer priority;
    private String status;
    private LocalDateTime completedAt;
    private Integer sortOrder;
}
