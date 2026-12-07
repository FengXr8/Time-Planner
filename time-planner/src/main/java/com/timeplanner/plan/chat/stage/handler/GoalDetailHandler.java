package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.llm.GoalDetailExtraction;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * GOAL_DETAIL：抽取目标详情 + 标题；考试类分流到 EXAM_PROFILE，技能类走 inferSubjects。
 *
 * 降级：LLM 失败 → 用原文当详情、科目留空请用户手填（会话不中断）；
 *      llm-enabled=false（离线/rule 自测）→ 用规则科目初稿，保证无网络也能走完全流程。
 */
@Component
public class GoalDetailHandler implements StageHandler {

    private final ChatLlmService llm;
    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public GoalDetailHandler(ChatLlmService llm,
                             ExamTypeService examTypes,
                             ExamProfileService profiles) {
        this.llm = llm;
        this.examTypes = examTypes;
        this.profiles = profiles;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.GOAL_DETAIL;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        if (text.length() < 2) {
            turn.say(StageTexts.GOAL_DETAIL_CLARIFY);
            return;
        }

        String detail = text;
        String titleSuggestion = null;
        if (turn.llmAllowed()) {
            GoalDetailExtraction r = llm.extractGoalDetailV2(turn.userId(), ChatSlotCodec.goalType(turn.slots()), text);
            turn.markLlm(r != null);
            if (r != null) {
                if (r.needClarify() && isBlank(r.goalDetail())) {
                    turn.say(StageTexts.GOAL_DETAIL_CLARIFY);
                    return;
                }
                if (!isBlank(r.goalDetail())) {
                    detail = r.goalDetail().trim();
                }
                titleSuggestion = r.titleSuggestion();
            }
        }

        // "四六级"未指明单场：先追问一次，不写槽位（下一轮按用户回复重新走本阶段）
        if (examTypes.cetAmbiguous(text + " " + (detail == null ? "" : detail))) {
            turn.say(StageTexts.CET_AMBIGUOUS_ASK);
            return;
        }

        ChatSlotCodec.putGoalDetail(turn.slots(), detail);
        if (!ChatSlotCodec.hasSlot(turn.slots(), ChatSlotCodec.TITLE) || turn.editing()) {
            String title = isBlank(titleSuggestion)
                    ? ChatSlotCodec.goalTypeLabel(turn.slots()) + " · " + detail
                    : titleSuggestion.trim();
            ChatSlotCodec.putTitle(turn.slots(), title);
        }

        // 摘要里改完目标详情：科目不动，直接回摘要
        if (turn.editing() && ChatSlotCodec.hasSlot(turn.slots(), ChatSlotCodec.SUBJECTS)) {
            turn.stage(ChatStage.SUMMARY_CONFIRM);
            turn.say(StageTexts.detailUpdated(ChatSlotCodec.title(turn.slots())), ChatSlotCodec.title(turn.slots()));
            return;
        }

        String goalType = ChatSlotCodec.goalType(turn.slots());
        GoalType type = GoalType.parseOrNull(goalType);
        if (type != null && type.isExamBranch()) {
            // 考试类：学科目交给 EXAM_PROFILE；这里先初始化字段视图，避免首帧空白
            String examCode = examTypes.resolveExamCode(
                    type.code(), detail + " " + ChatSlotCodec.title(turn.slots()));
            ExamTypeService.ExamTypeConfig config = examTypes.get(examCode);
            if (config != null) {
                ExamProfile profile = profiles.read(turn.examProfileJson(), type.code());
                profile.getFields().putIfAbsent("examCode", config.examCode());
                turn.setExamProfileJson(profiles.write(profile));
                ChatSlotCodec.putExamView(turn.slots(), ExamTypeService.viewPayload(
                        config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields())));
            }
            turn.stage(ChatStage.EXAM_PROFILE);
            turn.say(StageTexts.examProfileAskInitial(type.label()));
            return;
        }
        inferSubjects(turn, detail);
    }

    private void inferSubjects(Turn turn, String detail) {
        String goalType = ChatSlotCodec.goalType(turn.slots());
        String title = ChatSlotCodec.title(turn.slots());

        List<String> subjects = null;
        boolean llmOk = false;
        if (turn.llmAllowed()) {
            var si = llm.inferSubjects(turn.userId(), goalType, title, detail);
            turn.markLlm(si != null);
            if (si != null) {
                subjects = si.subjects();
                llmOk = true;
            }
        } else {
            // LLM 关闭（离线/超轮）：给出规则初稿，用户仍需确认
            subjects = ruleSubjects(goalType);
        }

        if (subjects != null && ChatSlotCodec.putSubjects(turn.slots(), subjects)) {
            turn.stage(ChatStage.SUBJECT_CONFIRM);
            turn.say(StageTexts.subjectsDraft(String.join(" / ", ChatSlotCodec.subjects(turn.slots()))));
            return;
        }

        turn.stage(ChatStage.SUBJECT_CONFIRM);
        turn.say(llmOk ? StageTexts.SUBJECT_ASK : StageTexts.SUBJECTS_DEGRADED);
    }

    /** LLM 不可用时的确定性科目初稿（不含模型输出，属于规则兜底） */
    static List<String> ruleSubjects(String goalType) {
        if ("SKILL".equals(goalType)) {
            return List.of("基础入门", "专项练习", "综合应用");
        }
        return List.of("公共课", "专业课一", "专业课二");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
