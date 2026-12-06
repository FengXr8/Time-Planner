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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DIAGNOSIS（模块 D v2 新增）：分模块自评。
 * <p>
 * - 配置为空（exam_type_config.diagnosis_modules 为空）→ 自动推进 MATERIAL，该问句不出现；
 * - 配置非空 → 把模块清单写入 examView 载荷并渲染诊断网格话术（第二波前端接 DIAGNOSIS_GRID 控件）。
 * <p>
 * 红线：模块清单与选项全由配置声明，本类不硬编码任何考试取值。
 */
@Component
public class DiagnosisHandler implements StageHandler {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public DiagnosisHandler(ExamTypeService examTypes, ExamProfileService profiles) {
        this.examTypes = examTypes;
        this.profiles = profiles;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.DIAGNOSIS;
    }

    @Override
    public void handle(Turn turn) {
        ExamTypeService.ExamTypeConfig config = currentConfig(turn);
        List<String> modules = (config == null || config.diagnosisModules() == null)
                ? List.of() : config.diagnosisModules();

        if (modules.isEmpty()) {
            // 配置为空：静默跳过，直进 MATERIAL（等价原 ASSESS→MATERIAL 流程）
            turn.stage(ChatStage.MATERIAL);
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("diagnosisModules", modules);
        ChatSlotCodec.putExamView(turn.slots(), payload);
        turn.say(StageTexts.DIAGNOSIS_ASK);
    }

    private ExamTypeService.ExamTypeConfig currentConfig(Turn turn) {
        String goalType = ChatSlotCodec.goalType(turn.slots());
        ExamProfile profile = profiles.read(turn.examProfileJson(), goalType);
        String examCode = profile.getFields().get("examCode");
        String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
        return examTypes.resolveConfig(goalType, examCode, hint);
    }
}
