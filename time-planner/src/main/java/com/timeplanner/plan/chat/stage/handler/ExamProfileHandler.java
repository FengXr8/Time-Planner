package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.service.ExamDimensionFlow;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * EXAM_PROFILE：按目标类型收集考试信息。
 * R1 口径：
 * - 字段：确定性必填校验（exam_type_config.required_fields），缺失就追问；
 * - 科目：用户手动输入（文本或卡片提交），accepted=false；
 * - 只写 exam_profile_json，不触发生成、不写缓存。
 * v2：配置声明了 dimensions 时，字段齐后按声明顺序逐个问（学段/备考段/已过科目/目标强度），
 *     全部填完才进科目输入；未声明维度的考试完全走原流程（零回归）。
 */
@Component
public class ExamProfileHandler implements StageHandler {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;
    private final ExamDimensionFlow dimensionFlow;

    public ExamProfileHandler(ExamTypeService examTypes, ExamProfileService profiles,
                              ExamDimensionFlow dimensionFlow) {
        this.examTypes = examTypes;
        this.profiles = profiles;
        this.dimensionFlow = dimensionFlow;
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

        // v2：维度槽位里的学段回写档案，供科目建议按学段映射（幼/小无科目三）
        String stageSlot = ChatSlotCodec.stage(turn.slots());
        if (stageSlot != null && !stageSlot.isBlank()) {
            profile.getFields().put("stage", stageSlot);
        }
        ExamDimensionFlow.Pending pending = dimensionFlow.next(config, turn.slots(), profile.getFields());
        if (pending != null) {
            touch(turn, config, profile, pending);
            turn.say(dimensionFlow.askText(pending));
            return;
        }

        List<String> missing = examTypes.missingFields(config, profile.getFields());
        if (!missing.isEmpty()) {
            touch(turn, config, profile, null);
            turn.say(StageTexts.examProfileAsk(missing));
            return;
        }

        if (!profile.hasSubjects()) {
            if (turn.hasText()) {
                List<String> names = profiles.parseSubjectNames(turn.text());
                if (!names.isEmpty()) {
                    profiles.withSubjects(profile, names);
                    touch(turn, config, profile, null);
                    turn.say(StageTexts.examProfileConfirm(String.join(" / ", names)));
                    return;
                }
            }
            touch(turn, config, profile, null);
            turn.say(StageTexts.EXAM_PROFILE_SUBJECTS_ASK);
            return;
        }

        touch(turn, config, profile, null);
        turn.say(StageTexts.examProfileConfirm(String.join(" / ", profileNames(profile))));
    }

    /** 写档案 + 写视图元数据：ChatViews 只读 slots 里的 _examView，不依赖 Spring 服务 */
    private void touch(Turn turn, ExamTypeService.ExamTypeConfig config, ExamProfile profile,
                       ExamDimensionFlow.Pending pending) {
        turn.setExamProfileJson(profiles.write(profile));
        Map<String, Object> payload = ExamTypeService.viewPayload(
                config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields()));
        if (pending != null) {
            payload.put("pendingDimension", dimensionFlow.viewPending(pending));
        }
        ChatSlotCodec.putExamView(turn.slots(), payload);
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
