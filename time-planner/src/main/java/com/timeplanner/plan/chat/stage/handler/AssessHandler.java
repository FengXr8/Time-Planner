package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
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

    public static String matchLevel(String text) {
        if (text == null || text.isEmpty()) {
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
