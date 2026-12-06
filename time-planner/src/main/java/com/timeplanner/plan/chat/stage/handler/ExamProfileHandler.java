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
 * EXAM_PROFILE：按目标类型收集考试信息。
 * R1 口径：
 * - 字段：确定性必填校验（exam_type_config.required_fields），缺失就追问；
 * - 科目：用户手动输入（文本或卡片提交），accepted=false；
 * - 只写 exam_profile_json，不触发生成、不写缓存。
 */
@Component
public class ExamProfileHandler implements StageHandler {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public ExamProfileHandler(ExamTypeService examTypes, ExamProfileService profiles) {
        this.examTypes = examTypes;
        this.profiles = profiles;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.EXAM_PROFILE;
    }

    @Override
    public void handle(Turn turn) {
        String goalType = ChatSlotCodec.goalType(turn.slots());
        ExamProfile profile = profiles.read(turn.examProfileJson(), goalType);

        String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
        String examCode = examTypes.resolveExamCode(goalType, hint);
        ExamTypeService.ExamTypeConfig config = examTypes.get(examCode);
        if (config == null) {
            // v2 白名单：非支持目标（如考 CPA）resolveExamCode 返回 null → 礼貌拒绝 + 展示支持列表，不推进、不建计划
            turn.say(StageTexts.unsupported(examTypes.supportedExamList()));
            return;
        }
        profile.getFields().putIfAbsent("examCode", config.examCode());

        List<String> missing = examTypes.missingFields(config, profile.getFields());
        if (!missing.isEmpty()) {
            touch(turn, config, profile);
            turn.say(StageTexts.examProfileAsk(missing));
            return;
        }

        if (!profile.hasSubjects()) {
            if (turn.hasText()) {
                List<String> names = profiles.parseSubjectNames(turn.text());
                if (!names.isEmpty()) {
                    profiles.withSubjects(profile, names);
                    touch(turn, config, profile);
                    turn.say(StageTexts.examProfileConfirm(String.join(" / ", names)));
                    return;
                }
            }
            touch(turn, config, profile);
            turn.say(StageTexts.EXAM_PROFILE_SUBJECTS_ASK);
            return;
        }

        touch(turn, config, profile);
        turn.say(StageTexts.examProfileConfirm(String.join(" / ", profileNames(profile))));
    }

    /** 写档案 + 写视图元数据：ChatViews 只读 slots 里的 _examView，不依赖 Spring 服务 */
    private void touch(Turn turn, ExamTypeService.ExamTypeConfig config, ExamProfile profile) {
        turn.setExamProfileJson(profiles.write(profile));
        ChatSlotCodec.putExamView(turn.slots(), ExamTypeService.viewPayload(
                config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields())));
    }


    private static List<String> profileNames(ExamProfile profile) {
        return profile.getSubjects() == null ? List.of()
                : profile.getSubjects().stream()
                .filter(java.util.Objects::nonNull)
                .map(com.timeplanner.plan.chat.dto.ExamSubject::getName)
                .filter(name -> name != null && !name.isBlank())
                .toList();
    }
}
