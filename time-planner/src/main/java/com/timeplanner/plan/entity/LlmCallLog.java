package com.timeplanner.plan.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * LLM 调用日志（对应表 llm_call_log）
 * 验收指标（30 用例一次解析成功率）与提示词对比实验的数据源
 */
@Data
@TableName("llm_call_log")
public class LlmCallLog {

    public static final String SOURCE_LLM = "LLM";
    public static final String SOURCE_LLM_RETRY = "LLM_RETRY";
    public static final String SOURCE_RULE_FALLBACK = "RULE_FALLBACK";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 触发用户 */
    private Long userId;

    private Long planId;

    /** 使用的模板 */
    private Long templateId;

    /** 场景：EXAM / SKILL / REPLAN */
    private String scene;

    /** 实验标记（对比实验专用，业务调用为 NULL） */
    private String experimentTag;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer latencyMs;

    /** 重试次数 */
    private Integer retryCount;

    /** 解析是否成功：1-成功 0-失败 */
    private Integer parseSuccess;

    /** 最终来源：LLM / LLM_RETRY / RULE_FALLBACK */
    private String finalSource;

    private String errorMsg;

    /** 原始返回（截断保存前 2000 字符） */
    private String rawResponse;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
