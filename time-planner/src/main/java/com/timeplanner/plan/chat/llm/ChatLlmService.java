package com.timeplanner.plan.chat.llm;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.mapper.PromptTemplateMapper;
import com.timeplanner.plan.service.LlmCallLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 对话层 LLM 参与点（《B1 方案》§3）——独立于计划生成器
 *
 * 与 LlmPlanGenerator 解耦的原因：
 * 1. 生成器是 @ConditionalOnProperty(generator=llm) 的条件 Bean，rule 模式下对话理解仍要能用；
 * 2. 参与点是"短小抽取"（8s 墙钟），与生成链路 90s 语义不同。
 *
 * 红线：返回 null 表示本次降级，绝不抛异常打断会话；提示词全部来自 prompt_template（不硬编码）；
 * llm_call_log 只留模型输出（截 2000），不落 prompt 全文与用户原文。
 */
@Service
public class ChatLlmService {

    private static final Logger log = LoggerFactory.getLogger(ChatLlmService.class);

    public static final String CODE_SUBJECT_INFER = "CHAT_SUBJECT_INFER";
    public static final String CODE_GOAL_DETAIL = "CHAT_GOAL_DETAIL";
    public static final String CODE_GOAL_TYPE_SUGGEST = "CHAT_GOAL_TYPE_SUGGEST";
    public static final String CODE_GOAL_DETAIL_V2 = "CHAT_GOAL_DETAIL_V2";
    public static final String CODE_HOURS = "CHAT_HOURS_EXTRACT";

    public static final String SCENE_INFER = "CHAT_INFER";
    public static final String SCENE_EXTRACT = "CHAT_EXTRACT";

    private final ChatClient chatClient;
    private final PromptTemplateMapper templateMapper;
    private final LlmCallLogService logService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final int timeoutSeconds;
    private final int retry;

    public ChatLlmService(ChatClient.Builder builder,
                          PromptTemplateMapper templateMapper,
                          LlmCallLogService logService,
                          ObjectMapper objectMapper,
                          @Value("${timeplanner.plan.chat.llm-enabled:true}") boolean enabled,
                          @Value("${timeplanner.plan.chat.slot-timeout-seconds:8}") int timeoutSeconds,
                          @Value("${timeplanner.plan.chat.slot-retry:1}") int retry) {
        this.chatClient = builder.build();
        this.templateMapper = templateMapper;
        this.logService = logService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.timeoutSeconds = timeoutSeconds;
        this.retry = Math.max(0, retry);
    }

    public boolean enabled() {
        return enabled;
    }

    /* ------------------------------ 参与点① ------------------------------ */

    /** 科目推断：失败返回 null（调用方走"手填科目"降级） */
    public SubjectsInference inferSubjects(Long userId, String goalType, String goalTitle, String goalDetail) {
        JsonNode node = call(CODE_SUBJECT_INFER, SCENE_INFER, userId, Map.of(
                "goalType", nvl(goalType),
                "goalTitle", nvl(goalTitle),
                "goalDetail", nvl(goalDetail)));
        if (node == null) {
            return null;
        }
        List<String> subjects = new ArrayList<>();
        JsonNode arr = node.path("subjects");
        if (arr.isArray()) {
            for (JsonNode item : arr) {
                String s = item.asText("").trim();
                if (!s.isEmpty()) {
                    subjects.add(s);
                }
            }
        }
        if (subjects.isEmpty()) {
            return null;
        }
        return new SubjectsInference(subjects, node.path("basis").asText(""));
    }

    /* ------------------------------ 参与点② ------------------------------ */

    public GoalDetailExtraction extractGoalDetail(Long userId, String goalType, String text) {
        JsonNode node = call(CODE_GOAL_DETAIL, SCENE_EXTRACT, userId, Map.of(
                "goalType", nvl(goalType),
                "userText", nvl(text)));
        if (node == null) {
            return null;
        }
        return new GoalDetailExtraction(
                node.path("goalDetail").asText(""),
                node.path("titleSuggestion").asText(""),
                node.path("needClarify").asBoolean(false),
                node.path("clarification").asText(""));
    }

    public HoursExtraction extractHours(Long userId, String text) {
        JsonNode node = call(CODE_HOURS, SCENE_EXTRACT, userId, Map.of("userText", nvl(text)));
        if (node == null) {
            return null;
        }
        BigDecimal amount = null;
        JsonNode a = node.path("amount");
        if (a.isNumber()) {
            amount = a.decimalValue();
        } else if (!a.asText("").isBlank()) {
            try {
                amount = new BigDecimal(a.asText().trim());
            } catch (NumberFormatException ignore) {
                amount = null;
            }
        }
        return new HoursExtraction(amount, node.path("unit").asText("WEEK"),
                node.path("needClarify").asBoolean(false),
                node.path("clarification").asText(""));
    }

    /** 给 GoalTypeSuggestService 用的通用模板调用；失败返回 null（降级不抛异常） */
    public JsonNode callTemplate(String code, String scene, Long userId, Map<String, String> vars) {
        return call(code, scene, userId, vars);
    }

    /** 目标详情抽取 V2：只抽详情 + 标题，不推断科目 */
    public GoalDetailExtraction extractGoalDetailV2(Long userId, String goalType, String text) {
        JsonNode node = call(CODE_GOAL_DETAIL_V2, SCENE_EXTRACT, userId, Map.of(
                "goalType", nvl(goalType),
                "userText", nvl(text)));
        if (node == null) {
            return null;
        }
        return new GoalDetailExtraction(
                node.path("goalDetail").asText(""),
                node.path("titleSuggestion").asText(""),
                node.path("needClarify").asBoolean(false),
                node.path("clarification").asText(""));
    }

    /* ------------------------------ 调用骨架 ------------------------------ */

    /**
     * 读取生效模板 → 渲染 → 墙钟超时调用 → 解析 JSON；任一环节失败返回 null。
     * 重试时把"上次输出不合法"的提示追加到提示词，让模型自我修正。
     */
    private JsonNode call(String code, String scene, Long userId, Map<String, String> vars) {
        if (!enabled) {
            return null;
        }
        PromptTemplate tpl = templateMapper.selectOne(new QueryWrapper<PromptTemplate>()
                .eq("code", code).eq("is_active", 1)
                .orderByDesc("version").last("LIMIT 1"));
        if (tpl == null) {
            log.warn("[ChatLlm] 模板 {} 无生效版本，本次降级", code);
            logService.record(userId, null, null, scene, 0, null, null, 0,
                    null, false, null, "模板缺失: " + code);
            return null;
        }

        String basePrompt = render(tpl.getTemplateText(), vars);
        String prompt = basePrompt;
        int maxAttempts = 1 + retry;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            long t0 = System.currentTimeMillis();
            String raw = null;
            Integer promptTokens = null;
            Integer completionTokens = null;
            try {
                ChatResponse resp = invoke(prompt);
                int latency = (int) (System.currentTimeMillis() - t0);
                raw = resp.getResult().getOutput().getText();
                Usage usage = resp.getMetadata() == null ? null : resp.getMetadata().getUsage();
                if (usage != null) {
                    promptTokens = usage.getPromptTokens();
                    completionTokens = usage.getCompletionTokens();
                }
                JsonNode node = parse(raw);
                logService.record(userId, null, tpl.getId(), scene, attempt,
                        promptTokens, completionTokens, latency, raw, true,
                        attempt == 0 ? LlmCallLog.SOURCE_LLM : LlmCallLog.SOURCE_LLM_RETRY, null);
                return node;
            } catch (Exception e) {
                int latency = (int) (System.currentTimeMillis() - t0);
                String err = errorText(e);
                logService.record(userId, null, tpl.getId(), scene, attempt,
                        promptTokens, completionTokens, latency, raw, false, null, err);
                log.warn("[ChatLlm] {} 第 {} 次调用失败：{}", code, attempt + 1, err);
                prompt = basePrompt + "\n\n上次输出不合法（" + err
                        + "）。请严格只输出符合上述字段的 JSON，不要输出任何解释或代码块标记。";
            }
        }
        return null;
    }

    /** 墙钟超时调用（可被子类覆写，单测无需真实网络） */
    protected ChatResponse invoke(String prompt) {
        return CompletableFuture
                .supplyAsync(() -> chatClient.prompt().user(prompt).call().chatResponse())
                .orTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .join();
    }

    /** 容忍 ```json 包裹与前后废话：截取第一个 '{' 到最后一个 '}' */
    JsonNode parse(String raw) throws Exception {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("空输出");
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("输出不含 JSON 对象");
        }
        return objectMapper.readTree(raw.substring(start, end + 1));
    }

    /** 占位符渲染：{key} ← vars[key]；缺失键保留原样便于排错 */
    static String render(String template, Map<String, String> vars) {
        String out = template;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue());
        }
        return out;
    }

    /** 错误信息脱敏：只留类型与短描述，最多 100 字（不落用户原文） */
    private String errorText(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause != cause.getCause()) {
            cause = cause.getCause();
        }
        String msg = cause instanceof TimeoutException
                ? "调用超时（>" + timeoutSeconds + "s）"
                : cause.getClass().getSimpleName() + ": " + String.valueOf(cause.getMessage());
        return msg.length() <= 100 ? msg : msg.substring(0, 100);
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
