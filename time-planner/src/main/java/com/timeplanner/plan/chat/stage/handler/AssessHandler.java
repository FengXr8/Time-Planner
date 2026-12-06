package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.entity.StudyPlan;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ASSESS：模板四选项（确定性），文本只做关键词映射，不调用 LLM。
 */
@Component
public class AssessHandler implements StageHandler {

    private static final Map<String, String> KEYWORDS = new LinkedHashMap<>();

    static {
        KEYWORDS.put("零基础", "ZERO");
        KEYWORDS.put("没学过", "ZERO");
        KEYWORDS.put("从零", "ZERO");
        KEYWORDS.put("入门", "BASIC");
        KEYWORDS.put("了解", "BASIC");
        KEYWORDS.put("中等", "INTERMEDIATE");
        KEYWORDS.put("一般", "INTERMEDIATE");
        KEYWORDS.put("扎实", "ADVANCED");
        KEYWORDS.put("熟练", "ADVANCED");
    }

    @Override
    public ChatStage stage() {
        return ChatStage.ASSESS;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();

        // v2 SKILL：先采集练习频率偏好（跳过考试配置分支），写入后再问基础水平
        if (isSkillScene(turn.slots())
                && ChatSlotCodec.practiceFrequency(turn.slots()) == null) {
            String frequency = matchPracticeFrequency(text);
            if (frequency == null) {
                turn.say(StageTexts.PRACTICE_FREQUENCY_ASK);
                return;
            }
            ChatSlotCodec.putPracticeFrequency(turn.slots(), frequency);
            turn.say(StageTexts.practiceFrequencyOk(frequency));
            return;
        }

        String level = matchLevel(text);

        // R1：跳过分支（用户明确说"跳过/不测/先不填"）
        if (level == null && isSkip(text)) {
            ChatSlotCodec.putBaseLevelSkipped(turn.slots(), true);
            turn.stage(ChatStage.MATERIAL);
            turn.say(StageTexts.ASSESS_SKIPPED);
            return;
        }

        if (level == null) {
            turn.say(StageTexts.ASSESS_RETRY);
            return;
        }
        ChatSlotCodec.putBaseLevel(turn.slots(), level);
        String label = ChatSlotCodec.baseLevelLabel(level);
        turn.stage(ChatStage.MATERIAL);
        turn.say(turn.editing() ? StageTexts.assessUpdated(label) : StageTexts.assessOk(label), label);
    }

    private static boolean isSkip(String text) {
        return text.contains("跳过") || text.contains("不测") || text.contains("先不填")
                || text.contains("先不做") || text.contains("不清楚") || text.contains("不确定");
    }

    /** 技能场景：OTHER 与旧值 SKILL 都映射到生成场景 SKILL（GoalType.toPlanGoalType 是唯一转换点） */
    private static boolean isSkillScene(Map<String, Object> slots) {
        GoalType type = GoalType.parseOrNull(ChatSlotCodec.goalType(slots));
        return type != null && StudyPlan.GOAL_TYPE_SKILL.equals(type.toPlanGoalType());
    }

    /** 练习频率偏好：先匹配配置选项，再匹配常见口语；"跳过/都行"按每日（默认最稳的节奏） */
    public static String matchPracticeFrequency(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        for (String option : StageTexts.PRACTICE_FREQUENCY_OPTIONS) {
            if (text.contains(option)) {
                return option;
            }
        }
        if (text.contains("每天") || text.contains("天天")) {
            return "每日";
        }
        if (text.contains("隔天") || text.contains("两天") || text.contains("每隔一天")) {
            return "隔日";
        }
        if (text.contains("周末")) {
            return "周末集中";
        }
        if (text.contains("跳过") || text.contains("随便") || text.contains("都行") || text.contains("无所谓")) {
            return "每日";
        }
        return null;
    }

    public static String matchLevel(String text) {        if (text == null || text.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, String> e : KEYWORDS.entrySet()) {
            if (text.contains(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }
}
