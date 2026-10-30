package com.timeplanner.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 分类新增/修改请求
 */
@Data
public class CategoryRequest {

    @NotBlank(message = "分类名称不能为空")
    private String name;

    /** 展示色，如 #409EFF */
    private String color;

    private Integer sort;

    private String description;
}
