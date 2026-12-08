package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.dto.ExamSubject;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DIAGNOSIS（模块 D v2 新增）：分模块自评。
 * <p>
 * - 网格问谁（v2 第六波）：优先已确认科目（考研等动态组合），配置模块与科目同粒度时按科目问；
 *   配置模块更细（如教资：综合素质 → 职业理念/法规…）时仍按配置问，科目为空则回退配置；
 * - 配置为空（exam_type_config.diagnosis_modules 为空）且无科目 → 自动推进 MATERIAL，该问句不出现；
 * - 非空 → 把模块清单写入 examView 载荷并渲染诊断网格话术（前端接 DIAGNOSIS_GRID 控件）。
 * <p>
 * 红线：模块清单与选项全由配置/用户科目声明，本类不硬编码任何考试取值。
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
        String goalType = ChatSlotCodec.goalType(turn.slots());
        ExamProfile profile = profiles.read(turn.examProfileJson(), goalType);
        ExamTypeService.ExamTypeConfig config = currentConfig(turn, profile);
        List<String> modules = gridModules(profile, config);

        if (modules.isEmpty()) {
            // 无科目也无配置：静默跳过，直进 MATERIAL（等价原 ASSESS→MATERIAL 流程）
            turn.stage(ChatStage.MATERIAL);
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("diagnosisModules", modules);
        ChatSlotCodec.putExamView(turn.slots(), payload);
        turn.say(StageTexts.DIAGNOSIS_ASK);
    }

    /**
     * 网格成员：配置模块若与已确认科目同粒度（存在名称互相包含，如同名或"英语"/"英语二"），
     * 说明该考试科目组合是动态的（考研），按科目问；否则模块更细（教资），保留配置模块。
     */
    private List<String> gridModules(ExamProfile profile, ExamTypeService.ExamTypeConfig config) {
        List<String> declared = (config == null || config.diagnosisModules() == null)
                ? List.of() : config.diagnosisModules();
        // 已确认科目清单：科目名非空即算（DIAGNOSIS 位于 SUBJECT_CONFIRM 之后）
        List<String> subjects = new ArrayList<>();
        if (profile.getSubjects() != null) {
            for (ExamSubject subject : profile.getSubjects()) {
                if (subject != null && subject.getName() != null && !subject.getName().isBlank()) {
                    subjects.add(subject.getName().trim());
                }
            }
        }
        if (subjects.isEmpty()) {
            return declared;
        }
        boolean subjectLevel = declared.isEmpty() || subjects.stream().anyMatch(s -> declared.stream()
                .anyMatch(m -> m.equals(s) || m.contains(s) || s.contains(m)));
        return subjectLevel ? subjects : declared;
    }

    private ExamTypeService.ExamTypeConfig currentConfig(Turn turn, ExamProfile profile) {
        String goalType = ChatSlotCodec.goalType(turn.slots());
        String examCode = profile.getFields().get("examCode");
        String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
        return examTypes.resolveConfig(goalType, examCode, hint);
    }
}
