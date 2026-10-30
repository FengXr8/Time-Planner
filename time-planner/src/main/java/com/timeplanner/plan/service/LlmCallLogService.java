package com.timeplanner.plan.service;

import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.mapper.LlmCallLogMapper;
import org.springframework.stereotype.Service;

/**
 * LLM 调用日志：每次调用留痕（token/延迟/重试/解析成败/最终来源/截断原文）
 * 是"30 用例一次解析成功率 ≥90%、重试后 ≥98%"验收指标与对比实验的数据源
 */
@Service
public class LlmCallLogService {

    /** 原始返回截断长度（DDL 注释约定） */
    private static final int RAW_MAX = 2000;

    private final LlmCallLogMapper logMapper;

    public LlmCallLogService(LlmCallLogMapper logMapper) {
        this.logMapper = logMapper;
    }

    /** 记录一次 LLM 调用（解析成功或失败都记） */
    public void record(Long userId, Long planId, Long templateId, String scene,
                       int retryCount, Integer promptTokens, Integer completionTokens,
                       int latencyMs, String rawResponse, boolean parseSuccess,
                       String finalSource, String errorMsg) {
        LlmCallLog log = new LlmCallLog();
        log.setUserId(userId);
        log.setPlanId(planId);
        log.setTemplateId(templateId);
        log.setScene(scene);
        log.setRetryCount(retryCount);
        log.setPromptTokens(promptTokens);
        log.setCompletionTokens(completionTokens);
        log.setLatencyMs(latencyMs);
        log.setRawResponse(truncate(rawResponse));
        log.setParseSuccess(parseSuccess ? 1 : 0);
        log.setFinalSource(finalSource);
        log.setErrorMsg(errorMsg == null ? null : truncate(errorMsg, 500));
        logMapper.insert(log);
    }

    /** 记录一次降级（L3：LLM 重试仍失败 → RULE 兜底） */
    public void recordFallback(Long userId, Long planId, String scene, int retryCount, String errorMsg) {
        LlmCallLog log = new LlmCallLog();
        log.setUserId(userId);
        log.setPlanId(planId);
        log.setScene(scene);
        log.setRetryCount(retryCount);
        log.setParseSuccess(0);
        log.setFinalSource(LlmCallLog.SOURCE_RULE_FALLBACK);
        log.setErrorMsg(errorMsg == null ? null : truncate(errorMsg, 500));
        logMapper.insert(log);
    }

    private String truncate(String s) {
        return truncate(s, RAW_MAX);
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
