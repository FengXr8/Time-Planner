package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * GOAL_TYPE：确定性关键词规则（LLM 不参与）
 * 文本里已经带了完整目标（"考研，华南师大数学"）时，直接进入详情/科目流程，避免让用户重复描述。
 */
@Component
public class GoalTypeHandler implements StageHandler {

    /** 关键词规则条目（public 供语义单测引用） */
    public record Rule(Pattern pattern, String code, String label) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("考公|公务员|事业单位|选调"), "EXAM", "考公 / 考研"),
            new Rule(Pattern.compile("考研|读研|升学|专升本|保研|高考|硕士"), "EXAM", "升学考试"),
            new Rule(Pattern.compile("资格|证|教资|四六级|雅思|托福|CPA|法考|执医"), "SKILL", "资格证书"),
            new Rule(Pattern.compile("技能|吉他|钢琴|编程|健身|写作|口语|摄影|绘画"), "SKILL", "其他学习目标"));

    private final GoalDetailHandler goalDetailHandler;

    public GoalTypeHandler(GoalDetailHandler goalDetailHandler) {
        this.goalDetailHandler = goalDetailHandler;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.GOAL_TYPE;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        Rule hit = match(text);
        if (hit == null) {
            turn.say(StageTexts.GOAL_TYPE_RETRY);
            return;
        }
        ChatSlotCodec.putGoalType(turn.slots(), hit.code(), hit.label());

        if (turn.editing()) {
            turn.stage(ChatStage.GOAL_DETAIL);
            turn.say(StageTexts.goalTypeUpdated(hit.label()), hit.label());
            return;
        }

        // 一句话里已经含目标详情（长度阈值很宽，宁可多走一步详情也不要吞掉用户信息）
        if (text.length() >= 8) {
            turn.stage(ChatStage.GOAL_DETAIL);
            goalDetailHandler.handle(turn);
            return;
        }

        turn.stage(ChatStage.GOAL_DETAIL);
        turn.say(StageTexts.goalTypeOk(hit.label()), hit.label());
    }

    public static Rule match(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        for (Rule r : RULES) {
            if (r.pattern().matcher(text).find()) {
                return r;
            }
        }
        return null;
    }
}
