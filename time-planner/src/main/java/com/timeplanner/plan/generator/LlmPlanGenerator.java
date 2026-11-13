package com.timeplanner.plan.generator;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.service.LlmCallLogService;
import com.timeplanner.plan.service.PromptTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * LLM 计划生成器（timeplanner.plan.generator=llm 时激活并 @Primary 顶替规则实现）
 * 三层防线中的 L1：BeanOutputConverter 解析失败重试 ≤ parseRetry 次，
 * 重试时把解析错误拼进提示词让模型自我修正；重试耗尽或调用层异常 → 抛异常交上层 L3 降级
 */
@Service
@Primary
@ConditionalOnProperty(name = "timeplanner.plan.generator", havingValue = "llm")
public class LlmPlanGenerator implements PlanGenerator {

    private static final Logger log = LoggerFactory.getLogger(LlmPlanGenerator.class);

    private final ChatClient chatClient;
    private final PromptTemplateService promptService;
    private final LlmCallLogService logService;
    private final int parseRetry;
    private final int timeoutSeconds;
    private final int callRetry;

    public LlmPlanGenerator(ChatClient.Builder builder, PromptTemplateService promptService,
                            LlmCallLogService logService,
                            @Value("${timeplanner.plan.parse-retry:2}") int parseRetry,
                            @Value("${timeplanner.plan.async-timeout-seconds:90}") int timeoutSeconds,
                            @Value("${timeplanner.plan.call-retry:2}") int callRetry) {
        this.chatClient = builder.build();
        this.promptService = promptService;
        this.logService = logService;
        this.parseRetry = parseRetry;
        this.timeoutSeconds = timeoutSeconds;
        this.callRetry = callRetry;
    }

    @Override
    public String name() {
        return "LLM";
    }

    @Override
    public PlanSuggestion generate(PlanContext ctx) {
        PromptTemplate tpl = promptService.loadActive(ctx.scene());
        if (tpl == null) {
            throw new IllegalStateException("场景 " + ctx.scene() + " 无生效的提示词模板");
        }
        String rendered = promptService.render(tpl.getTemplateText(), ctx.toMap());
        BeanOutputConverter<PlanSuggestion> converter = new BeanOutputConverter<>(PlanSuggestion.class);
        // 双保险：模板第 7 条 + converter 自动生成的 JSON Schema 格式说明
        String fullPrompt = rendered + "\n\n" + converter.getFormat();

        int maxAttempts = 1 + parseRetry;
        String prompt = fullPrompt;
        Exception lastError = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            long t0 = System.currentTimeMillis();
            String content = null;
            Integer promptTokens = null;
            Integer completionTokens = null;
            try {
                // callWithRetry 内部处理临时性错误（429/超时/5xx/网络异常）的退避重试，
                // 非临时性错误（401/402/404）或重试耗尽则抛出，交上层 L3 降级
                ChatResponse resp = callWithRetry(ctx, tpl, attempt, prompt);
                int latency = (int) (System.currentTimeMillis() - t0);
                content = resp.getResult().getOutput().getText();
                Usage usage = resp.getMetadata().getUsage();
                if (usage != null) {
                    promptTokens = usage.getPromptTokens();
                    completionTokens = usage.getCompletionTokens();
                }
                // 显式识别截断：max-tokens 触发时 JSON 必然不完整，继续走解析重试只会烧 token。
                // 直接按调用失败留痕并抛给上层 L3 降级，避免被误记为"解析失败"。
                String finishReason = resp.getResult().getMetadata() == null
                        ? null : resp.getResult().getMetadata().getFinishReason();
                if ("length".equalsIgnoreCase(finishReason)) {
                    throw new IllegalStateException("输出被 max-tokens 截断（finish_reason=length）");
                }
                try {
                    PlanSuggestion suggestion = converter.convert(content);
                    logService.record(ctx.userId(), ctx.planId(), tpl.getId(), ctx.scene(), attempt,
                            promptTokens, completionTokens, latency, content, true,
                            attempt == 0 ? LlmCallLog.SOURCE_LLM : LlmCallLog.SOURCE_LLM_RETRY, null);
                    return suggestion;
                } catch (Exception parseErr) {
                    lastError = parseErr;
                    logService.record(ctx.userId(), ctx.planId(), tpl.getId(), ctx.scene(), attempt,
                            promptTokens, completionTokens, latency, content, false, null,
                            "解析失败: " + parseErr.getMessage());
                    // L1：把解析错误拼进提示词，让模型自我修正
                    prompt = fullPrompt + "\n\n上次输出解析失败，错误信息：" + parseErr.getMessage()
                            + "\n请严格按上述 JSON 格式重新输出，不要输出任何 JSON 以外的内容。";
                    log.warn("[LlmPlan] 第 {} 次解析失败，准备重试：{}", attempt + 1, parseErr.getMessage());
                }
            } catch (Exception callErr) {
                int latency = (int) (System.currentTimeMillis() - t0);
                Throwable cause = unwrap(callErr);
                String errMsg = cause instanceof TimeoutException
                        ? "调用超时（>" + timeoutSeconds + "s）"
                        : cause.getMessage();
                logService.record(ctx.userId(), ctx.planId(), tpl.getId(), ctx.scene(), attempt,
                        promptTokens, completionTokens, latency, content, false, null,
                        "调用失败: " + errMsg);
                // callWithRetry 已耗尽临时性重试或错误非临时性，直接抛出让上层 L3 降级
                throw new RuntimeException("LLM 调用失败: " + errMsg, callErr);
            }
        }
        throw new RuntimeException("LLM 输出经 " + maxAttempts + " 次尝试仍无法解析: "
                + (lastError == null ? "unknown" : lastError.getMessage()), lastError);
    }

    /**
     * 带临时性错误退避重试的 LLM 调用。
     * 429（限流）、超时、5xx、网络异常 → 指数退避重试；401/402/404 等非临时性错误立即抛出。
     * 每次失败均留痕 llm_call_log，重试耗尽后抛出交上层 L3 降级。
     */
    private ChatResponse callWithRetry(PlanContext ctx, PromptTemplate tpl, int attempt, String prompt) {
        Exception lastCallErr = null;
        for (int cr = 0; cr <= callRetry; cr++) {
            try {
                final String currentPrompt = prompt;
                return CompletableFuture
                        .supplyAsync(() -> chatClient.prompt().user(currentPrompt).call().chatResponse())
                        .orTimeout(timeoutSeconds, TimeUnit.SECONDS)
                        .join();
            } catch (Exception e) {
                lastCallErr = e;
                Throwable cause = unwrap(e);
                // 非临时性错误（401/402/404 等）或最后一次重试 → 抛出
                if (!isTransient(cause) || cr == callRetry) {
                    throw e;
                }
                long backoff = (long) Math.pow(2, cr + 1) * 1000L; // 2s, 4s
                String errMsg = cause instanceof TimeoutException
                        ? "调用超时（>" + timeoutSeconds + "s）"
                        : cause.getMessage();
                log.warn("[LlmPlan] planId={} 临时性错误，{}ms 退避后重试({}/{}): {}",
                        ctx.planId(), backoff, cr + 1, callRetry, errMsg);
                logService.record(ctx.userId(), ctx.planId(), tpl.getId(), ctx.scene(), attempt,
                        null, null, 0, null, false, null,
                        "调用失败(退避重试" + (cr + 1) + "): " + errMsg);
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        throw new RuntimeException("LLM 调用失败(临时性错误重试耗尽)", lastCallErr);
    }

    /** 解包 CompletionException，返回真实异常 */
    private static Throwable unwrap(Throwable t) {
        Throwable c = t;
        while (c instanceof java.util.concurrent.CompletionException && c.getCause() != null) {
            c = c.getCause();
        }
        return c;
    }

    /** 判断是否为临时性错误（可退避重试）：429/5xx/超时/网络异常 */
    private static boolean isTransient(Throwable t) {
        if (t instanceof TimeoutException) return true;
        if (t instanceof IOException) return true;
        // 遍历 cause 链查找带状态码的 HTTP 异常
        Throwable c = t;
        while (c != null) {
            if (c instanceof RestClientResponseException rce) {
                int sc = rce.getStatusCode().value();
                return sc == 429 || sc >= 500;
            }
            c = c.getCause();
        }
        return false;
    }
}
