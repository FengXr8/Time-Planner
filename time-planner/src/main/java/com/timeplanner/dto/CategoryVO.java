package com.timeplanner.dto;

import lombok.Data;

/**
 * 分类视图
 */
@Data
public class CategoryVO {

    private Long id;
    private String name;
    private String color;
    private Integer sort;
    private String description;
}
