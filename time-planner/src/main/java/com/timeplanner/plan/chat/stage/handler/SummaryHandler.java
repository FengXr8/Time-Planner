package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SUMMARY_CONFIRM：核对摘要。
 * 文本只支持"改计划名称"这一种确定性改法（与前端示例一致），其余修改一律走 SUMMARY 行内"修改"（GOTO_SLOT）。
 */
@Component
public class SummaryHandler implements StageHandler {

    private static final Pattern TITLE_CHANGE = Pattern.compile(
            "(?:计划名称|标题|名字|名称)?\\s*(?:改成|改为|改叫|换成|叫)\\s*[:：]?\\s*(.{2,100})");

    @Override
    public ChatStage stage() {
        return ChatStage.SUMMARY_CONFIRM;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();

        if (turn.hasText() && (text.contains("名称") || text.contains("标题") || text.startsWith("改成")
                || text.startsWith("改为") || text.contains("叫"))) {
            Matcher m = TITLE_CHANGE.matcher(text);
            if (m.find()) {
                String title = m.group(1).trim();
                ChatSlotCodec.putTitle(turn.slots(), title);
                turn.say(StageTexts.titleUpdated(ChatSlotCodec.title(turn.slots())), ChatSlotCodec.title(turn.slots()));
                return;
            }
        }

        List<String> missing = ChatSlotCodec.validateRequiredSlots(turn.slots(), turn.examProfileJson());
        turn.say(StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing)));
    }
}
