package com.timeplanner.dto;

import lombok.Data;

/** 按分类聚合的投入时长（模块 F 饼图） */
@Data
public class StatsCategoryVO {
    private Long categoryId;
    private String categoryName;
    private String categoryColor;
    private Integer minutes;
}
