package com.timeplanner.plan.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 计划阶段（对应表 plan_phase，意图层）
 * 同一 plan_id 下按 version 留档，seq 从 1 开始
 */
@Data
@TableName("plan_phase")
public class PlanPhase {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    /** 版本号 */
    private Integer version;

    /** 阶段序号（从 1 开始） */
    private Integer seq;

    /** 阶段名（如：基础巩固期） */
    private String name;

    /** 阶段目标描述 */
    private String goal;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
