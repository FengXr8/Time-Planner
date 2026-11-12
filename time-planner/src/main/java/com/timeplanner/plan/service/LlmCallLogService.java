package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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

    // ---------- 管理员查询方法（模块 G） ----------

    /**
     * 分页查询调用日志
     * @param page 页码（从 1 开始）
     * @param size 每页条数
     * @param scene 场景筛选（可空）
     * @param planId 计划 ID 筛选（可空）
     * @param parseSuccess 解析是否成功（可空）
     * @param finalSource 最终来源（可空）
     */
    public Page<LlmCallLog> page(long page, long size, String scene, Long planId,
                                 Integer parseSuccess, String finalSource) {
        QueryWrapper<LlmCallLog> qw = new QueryWrapper<>();
        if (scene != null && !scene.isBlank()) qw.eq("scene", scene);
        if (planId != null) qw.eq("plan_id", planId);
        if (parseSuccess != null) qw.eq("parse_success", parseSuccess);
        if (finalSource != null && !finalSource.isBlank()) qw.eq("final_source", finalSource);
        qw.orderByDesc("id");
        return logMapper.selectPage(new Page<>(page, size), qw);
    }

    /** 按 ID 获取日志详情 */
    public LlmCallLog getById(Long id) {
        return logMapper.selectById(id);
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
