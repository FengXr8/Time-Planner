package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * MATERIAL：本期只收纯文本粘贴（≤5000 字，B1 范围收缩；PDF 解析归 B2）。
 * 存进 referenceMaterial 槽位，plan_material 表建表但不写入。
 */
@Component
public class MaterialHandler implements StageHandler {

    @Override
    public ChatStage stage() {
        return ChatStage.MATERIAL;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        if (text.isEmpty()) {
            turn.say(StageTexts.MATERIAL_ASK);
            return;
        }
        if (text.length() > ChatSlotCodec.MATERIAL_MAX) {
            turn.say(StageTexts.MATERIAL_OVER_LIMIT);
            return;
        }
        ChatSlotCodec.putMaterial(turn.slots(), text);
        turn.stage(ChatStage.SUMMARY_CONFIRM);
        turn.say(StageTexts.materialOk(text.length()) + "\n" + summaryText(turn.slots(), turn.examProfileJson()));
    }

    /** 摘要话术与"还差什么"共用同一份必填校验（带 examProfileJson 投影校验） */
    static String summaryText(java.util.Map<String, Object> slots, String examProfileJson) {
        List<String> missing = ChatSlotCodec.validateRequiredSlots(slots, examProfileJson);
        return StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing));
    }
}
