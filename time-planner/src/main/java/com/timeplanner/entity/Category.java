package com.timeplanner.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 时间分类（用户私有，对应表 category）
 */
@Data
@TableName("category")
public class Category {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String name;

    /** 展示色，如 #409EFF */
    private String color;

    private Integer sort;

    /** 是否计入学习投入（模块 F 统计用） */
    private Integer isStudy;

    /** 预留：user-用户私有 public-公共字典 */
    private String scope;

    private String description;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
