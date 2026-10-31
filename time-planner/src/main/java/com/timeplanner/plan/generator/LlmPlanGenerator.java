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

    public LlmPlanGenerator(ChatClient.Builder builder, PromptTemplateService promptService,
                            LlmCallLogService logService,
                            @Value("${timeplanner.plan.parse-retry:2}") int parseRetry,
                            @Value("${timeplanner.plan.async-timeout-seconds:90}") int timeoutSeconds) {
        this.chatClient = builder.build();
        this.promptService = promptService;
        this.logService = logService;
        this.parseRetry = parseRetry;
        this.timeoutSeconds = timeoutSeconds;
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
                ChatResponse resp = CompletableFuture
                        .supplyAsync(() -> chatClient.prompt().user(prompt).call().chatResponse())
                        .orTimeout(timeoutSeconds, TimeUnit.SECONDS)
                        .join();
                int latency = (int) (System.currentTimeMillis() - t0);
                content = resp.getResult().getOutput().getText();
                Usage usage = resp.getMetadata().getUsage();
                if (usage != null) {
                    promptTokens = usage.getPromptTokens();
                    completionTokens = usage.getCompletionTokens();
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
                // orTimeout 触发时 join() 抛 CompletionException(TimeoutException)，解包取真实原因
                Throwable cause = callErr;
                if (callErr instanceof java.util.concurrent.CompletionException && callErr.getCause() != null) {
                    cause = callErr.getCause();
                }
                String errMsg = cause instanceof TimeoutException
                        ? "调用超时（>" + timeoutSeconds + "s）"
                        : cause.getMessage();
                logService.record(ctx.userId(), ctx.planId(), tpl.getId(), ctx.scene(), attempt,
                        promptTokens, completionTokens, latency, content, false, null,
                        "调用失败: " + errMsg);
                // 调用层异常（网络/鉴权/超时）重试无意义，直接抛出让上层 L3 降级
                throw new RuntimeException("LLM 调用失败: " + errMsg, callErr);
            }
        }
        throw new RuntimeException("LLM 输出经 " + maxAttempts + " 次尝试仍无法解析: "
                + (lastError == null ? "unknown" : lastError.getMessage()), lastError);
    }
}
