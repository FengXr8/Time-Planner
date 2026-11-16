package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.service.GoalTypeSuggestService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * GOAL_TYPE：四类关键词规则 + 否定/并列升级 + 自由文本 fallback。
 * 红线：
 * 1. 关键词命中不直接落库，先给识别确认卡；
 * 2. 否定句 / 并列多目标 → 不用规则裁决，升级 LLM 候选；
 * 3. 用户点卡片（SET_GOAL_TYPE）才是权威输入。
 */
@Component
public class GoalTypeHandler implements StageHandler {

    public record Rule(Pattern pattern, String code, String label) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("考研|读研|保研|硕士|专升本|升学"), "POSTGRAD", "考研"),
            new Rule(Pattern.compile("考公|公务员|事业单位|选调|国考|省考|考编"), "CIVIL", "考公"),
            new Rule(Pattern.compile("教资|教师资格|四六级|普通话|计算机二级|软考|软件测评|法考|CPA|CFA"), "CERT", "资格证书"),
            new Rule(Pattern.compile("技能|吉他|钢琴|编程|健身|写作|口语|摄影|绘画"), "OTHER", "其他学习目标")
    );

    /** 命中关键词但句中出现否定词 → 规则不可信 */
    private static final Pattern NEGATION = Pattern.compile("不|别|除了|放弃|不是");

    private final GoalTypeSuggestService suggestService;

    public GoalTypeHandler(GoalTypeSuggestService suggestService) {
        this.suggestService = suggestService;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.GOAL_TYPE;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        if (text.isEmpty()) {
            turn.say(StageTexts.GOAL_TYPE_RETRY);
            return;
        }

        List<Rule> hits = matches(text);
        boolean negated = NEGATION.matcher(text).find();

        // 纯肯定且只命中一类：给识别确认卡，不落库
        if (hits.size() == 1 && !negated) {
            Rule hit = hits.get(0);
            ChatSlotCodec.setGoalSuggest(turn.slots(), List.of(ruleCandidate(hit)));
            turn.say(StageTexts.goalTypeRecognized(hit.label()), hit.label());
            return;
        }

        // 未命中 / 否定 / 并列：升级 LLM 候选（受轮次上限约束）
        GoalTypeSuggestService.SuggestResult result = turn.llmAllowed()
                ? suggestService.suggest(turn.userId(), text)
                : new GoalTypeSuggestService.SuggestResult(List.of(), false);
        if (result.attempted()) {
            turn.markLlm(!result.candidates().isEmpty());
        }
        if (result.candidates().isEmpty()) {
            ChatSlotCodec.clearGoalSuggest(turn.slots());
            turn.say(StageTexts.GOAL_TYPE_RETRY);
            return;
        }
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (GoalTypeSuggestService.Candidate candidate : result.candidates()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("goalType", candidate.goalType());
            item.put("label", candidate.label());
            item.put("confidence", candidate.confidence());
            item.put("reason", candidate.reason());
            candidates.add(item);
        }
        ChatSlotCodec.setGoalSuggest(turn.slots(), candidates);
        turn.say(StageTexts.GOAL_TYPE_SUGGEST_HINT);
    }

    /** 保留给单测：首个命中规则（不落库） */
    public static Rule match(String text) {
        List<Rule> hits = matches(text);
        return hits.isEmpty() ? null : hits.get(0);
    }

    /** 全部命中规则，按 code 去重（用于并列判断） */
    public static List<Rule> matches(String text) {
        List<Rule> hits = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return hits;
        }
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(text).find() && codes.add(rule.code())) {
                hits.add(rule);
            }
        }
        return hits;
    }

    private static Map<String, Object> ruleCandidate(Rule rule) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("goalType", rule.code());
        item.put("label", rule.label());
        item.put("confidence", 1.0);
        item.put("reason", "关键词命中");
        return item;
    }
}
