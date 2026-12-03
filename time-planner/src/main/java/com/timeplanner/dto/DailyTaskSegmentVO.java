package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 每日任务分段视图（与 DailyTaskVO.segments 搭配使用）。
 * completedAt 用 LocalDateTime，与 DailyTaskVO 保持一致。
 */
@Data
public class DailyTaskSegmentVO {

    private Long id;
    private Integer seq;
    private Integer estMinutes;
    private String status;
    private LocalDateTime completedAt;
}
