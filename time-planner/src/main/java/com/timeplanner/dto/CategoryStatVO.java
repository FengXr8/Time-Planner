package com.timeplanner.dto;

import lombok.Data;

/**
 * 按分类聚合的时长统计
 */
@Data
public class CategoryStatVO {

    private Long categoryId;
    private String categoryName;
    private String categoryColor;
    private Integer minutes;
}
