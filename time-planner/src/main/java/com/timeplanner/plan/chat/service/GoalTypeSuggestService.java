package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 自由文本分类 fallback：仅在关键词未命中 / 否定 / 并列时调用。
 * 返回候选，绝不直接落库；用户点选后才由 SET_GOAL_TYPE 写入。
 */
@Service
public class GoalTypeSuggestService {

    public record Candidate(String goalType, String label, double confidence, String reason) {
    }

    /** attempted=false 表示未调用模型（开关关闭），不参与降级 streak */
    public record SuggestResult(List<Candidate> candidates, boolean attempted) {
    }

    private final ChatLlmService llm;

    public GoalTypeSuggestService(ChatLlmService llm) {
        this.llm = llm;
    }

    public SuggestResult suggest(Long userId, String userText) {
        if (!llm.enabled()) {
            return new SuggestResult(List.of(), false);
        }
        JsonNode node = llm.callTemplate(
                ChatLlmService.CODE_GOAL_TYPE_SUGGEST,
                ChatLlmService.SCENE_INFER,
                userId,
                Map.of("userText", userText == null ? "" : userText));
        return new SuggestResult(parse(node), true);
    }

    private List<Candidate> parse(JsonNode node) {
        if (node == null) {
            return List.of();
        }
        List<Candidate> out = new ArrayList<>();
        JsonNode array = node.path("candidates");
        if (!array.isArray()) {
            return out;
        }
        for (JsonNode item : array) {
            GoalType type = GoalType.parseOrNull(item.path("goalType").asText(""));
            if (type == null || !type.isNewChoice()) {
                continue;
            }
            double confidence = item.path("confidence").asDouble(0);
            if (confidence < 0 || confidence > 1) {
                confidence = 0;
            }
            out.add(new Candidate(type.code(), type.label(), confidence,
                    item.path("reason").asText("")));
            if (out.size() >= 3) {
                break;
            }
        }
        return out;
    }
}
