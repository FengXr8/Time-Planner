package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 某日记录概览：总时长、未记录时长、按分类聚合
 */
@Data
public class TimeBlockSummaryVO {

    private LocalDate date;
    /** 已记录总分钟 */
    private Integer totalMinutes;
    /** 记录条数 */
    private Integer blockCount;
    /** 未记录分钟（1440 - totalMinutes） */
    private Integer unrecordedMinutes;
    /** 按分类聚合 */
    private List<CategoryStatVO> byCategory;
}
