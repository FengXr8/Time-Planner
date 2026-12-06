package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * MATERIAL：本期只收纯文本粘贴（≤5000 字，B1 范围收缩；PDF 解析归 B2）。
 * 存进 referenceMaterial 槽位，plan_material 表建表但不写入。
 * v2：配置声明了节级大纲的考试在此提示"可直接跳过使用预置大纲"（跳过时由 ChatConfirmOps 写入默认值）。
 */
@Component
public class MaterialHandler implements StageHandler {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public MaterialHandler(ExamTypeService examTypes, ExamProfileService profiles) {
        this.examTypes = examTypes;
        this.profiles = profiles;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.MATERIAL;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        if (text.isEmpty()) {
            String hint = hasDefaultSyllabus(turn) ? StageTexts.MATERIAL_DEFAULT_HINT + "\n" : "";
            turn.say(hint + StageTexts.MATERIAL_ASK);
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

    /** 该考试是否配置了可用的节级大纲（配置为空时不加提示，保持原文案） */
    private boolean hasDefaultSyllabus(Turn turn) {
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
        ExamTypeService.ExamTypeConfig config = examTypes.resolveConfig(
                ChatSlotCodec.goalType(turn.slots()), profile.getFields().get("examCode"), hint);
        return !examTypes.defaultSyllabusText(config, ChatSlotCodec.subjects(turn.slots())).isEmpty();
    }

    /** 摘要话术与"还差什么"共用同一份必填校验（带 examProfileJson 投影校验） */
    static String summaryText(java.util.Map<String, Object> slots, String examProfileJson) {
        List<String> missing = ChatSlotCodec.validateRequiredSlots(slots, examProfileJson);
        return StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing));
    }
}
