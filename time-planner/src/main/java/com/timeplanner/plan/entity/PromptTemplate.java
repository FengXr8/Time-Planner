package com.timeplanner.plan.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 提示词模板（对应表 prompt_template）
 * 永不硬编码红线：业务调用取 is_active=1 的最新版；strategy_group 仅供对比实验
 */
@Data
@TableName("prompt_template")
public class PromptTemplate {

    public static final String CODE_EXAM_PLAN = "EXAM_PLAN";
    public static final String CODE_SKILL_PLAN = "SKILL_PLAN";
    public static final String CODE_REPLAN = "REPLAN";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模板编码：EXAM_PLAN / SKILL_PLAN / REPLAN */
    private String code;

    /** 模板版本号 */
    private Integer version;

    /** 场景：EXAM / SKILL / REPLAN */
    private String scene;

    /** 模板正文（含 {占位符}） */
    private String templateText;

    /** 实验分组 S1~S4（业务模板为 NULL） */
    private String strategyGroup;

    /** 业务调用取 is_active=1 的最新版 */
    private Integer isActive;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
