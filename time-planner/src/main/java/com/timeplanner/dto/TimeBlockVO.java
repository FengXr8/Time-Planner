package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 时间块视图（含分类名称与颜色，前端直接渲染）
 */
@Data
public class TimeBlockVO {

    private Long id;
    private Long categoryId;
    private String categoryName;
    private String categoryColor;
    private LocalDate blockDate;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer durationMinutes;
    private String note;
    private String source;
}
