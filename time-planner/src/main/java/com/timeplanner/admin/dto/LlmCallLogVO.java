package com.timeplanner.admin.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * LLM 调用日志展示对象
 */
@Data
public class LlmCallLogVO {
    private Long id;
    private Long userId;
    private Long planId;
    private Long templateId;
    private String scene;
    private String experimentTag;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer latencyMs;
    private Integer retryCount;
    private Integer parseSuccess;
    private String finalSource;
    private String errorMsg;
    private String rawResponse;
    private LocalDateTime createdAt;
}
