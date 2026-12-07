package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatPendingConfirm;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.service.ExamDimensionFlow;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 确定性控件提交（POST confirm）：零 LLM，全部规则校验；每个 op 都是赋值而非累加 */
@Service
public class ChatConfirmOps {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;
    private final ExamDimensionFlow dimensionFlow;

    public ChatConfirmOps(ExamTypeService examTypes, ExamProfileService profiles,
                          ExamDimensionFlow dimensionFlow) {
        this.examTypes = examTypes;
        this.profiles = profiles;
        this.dimensionFlow = dimensionFlow;
    }

    public void apply(Turn turn, String opKind, Map<String, Object> payload) {
        Map<String, Object> body = payload == null ? Map.of() : payload;
        switch (opKind) {
            case "SET_GOAL_TYPE" -> setGoalType(turn, body);
            case "SET_SUBJECTS" -> setSubjects(turn, body);
            case "ACCEPT_DEADLINE" -> acceptDeadline(turn);
            case "SET_DEADLINE" -> setDeadline(turn, body);
            case "SET_HOURS" -> setHours(turn, body);
            case "SET_BASE_LEVEL" -> setBaseLevel(turn, body);
            case "SKIP_BASE_LEVEL" -> skipBaseLevel(turn);
            case "SET_MATERIAL" -> setMaterial(turn, body, false);
            case "SKIP_MATERIAL" -> setMaterial(turn, body, true);
            case "SET_EXAM_FIELDS" -> setExamFields(turn, body);
            case "ACCEPT_EXAM_SUBJECTS" -> acceptExamSubjects(turn);
            case "EDIT_EXAM_SUBJECTS" -> editExamSubjects(turn, false);
            case "REJECT_EXAM_SUBJECTS" -> editExamSubjects(turn, true);
            case "SET_EXAM_DIMENSIONS" -> setExamDimensions(turn, body);
            case "SET_DIAGNOSIS" -> setDiagnosis(turn, body);
            case "GOTO_SLOT" -> gotoSlot(turn, body);
            default -> throw new ChatApiException(400, "未支持的操作：" + opKind);
        }
    }

    /* ------------------------------ 目标类型 ------------------------------ */

    private void setGoalType(Turn turn, Map<String, Object> body) {
        GoalType type = GoalType.parse(str(body, "goalType"));
        if (!type.isNewChoice()) {
            throw new ChatApiException(400, "请选择更精确的分类（考研 / 考公 / 资格证书 / 其他）");
        }
        String label = str(body, "goalTypeLabel");
        ChatSlotCodec.putGoalType(turn.slots(), type.code(),
                label == null || label.isBlank() ? type.label() : label);
        ChatSlotCodec.clearGoalSuggest(turn.slots());
        // 目标类型变了：旧考试档案作废，避免 examCode 串味
        turn.setExamProfileJson(null);
        ChatSlotCodec.clearExamView(turn.slots());

        String shown = ChatSlotCodec.goalTypeLabel(turn.slots());
        turn.stage(ChatStage.GOAL_DETAIL);
        turn.say(turn.editing() ? StageTexts.goalTypeUpdated(shown) : StageTexts.goalTypeOk(shown), shown);
    }

    /* ------------------------------ 科目 / 日期 / 投入 / 基础 ------------------------------ */

    private void setSubjects(Turn turn, Map<String, Object> body) {
        List<String> raw = new ArrayList<>();
        if (body.get("subjects") instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) {
                    raw.add(String.valueOf(o));
                }
            }
        }
        if (!ChatSlotCodec.putSubjects(turn.slots(), raw)) {
            throw new ChatApiException(400, "至少保留 1 个科目");
        }
        String joined = String.join(" / ", ChatSlotCodec.subjects(turn.slots()));
        turn.stage(ChatStage.DEADLINE);
        turn.say(turn.editing() ? StageTexts.subjectUpdated(joined) : StageTexts.subjectOk(joined), joined);
    }

    private void acceptDeadline(Turn turn) {
        ChatPendingConfirm pending = ChatSlotCodec.pending(turn.slots());
        if (pending == null || pending.getValue() == null) {
            throw new ChatApiException(400, "没有待确认的日期");
        }
        LocalDate date = ChatSlotCodec.parseIso(pending.getValue());
        if (date == null || !date.isAfter(turn.today())) {
            ChatSlotCodec.clearPending(turn.slots());
            throw new ChatApiException(400, "日期已过期，请重新给一个日期");
        }
        ChatSlotCodec.putDeadline(turn.slots(), date);
        ChatSlotCodec.clearPending(turn.slots());
        String display = ChatDateParser.formatCn(date);
        turn.stage(ChatStage.HABIT);
        turn.say(turn.editing() ? StageTexts.deadlineUpdated(display) : StageTexts.deadlineOk(display), display);
    }

    private void setDeadline(Turn turn, Map<String, Object> body) {
        String raw = str(body, "deadline");
        LocalDate date = ChatSlotCodec.parseIso(raw);
        if (date == null) {
            throw new ChatApiException(400, "日期格式不正确（yyyy-MM-dd）");
        }
        if (!date.isAfter(turn.today())) {
            throw new ChatApiException(400, "日期必须晚于今天");
        }
        ChatSlotCodec.putDeadline(turn.slots(), date);
        ChatSlotCodec.clearPending(turn.slots());
        String display = ChatDateParser.formatCn(date);
        turn.stage(ChatStage.HABIT);
        turn.say(turn.editing() ? StageTexts.deadlineUpdated(display) : StageTexts.deadlineOk(display), display);
    }

    private void setHours(Turn turn, Map<String, Object> body) {
        BigDecimal hours = decimal(body.get("weeklyHours"));
        if (hours == null) {
            throw new ChatApiException(400, "请填写每周投入小时数");
        }
        if (!ChatSlotCodec.validHours(hours)) {
            throw new ChatApiException(400, "每周投入需在 0.5~70 小时之间");
        }
        ChatSlotCodec.putWeeklyHours(turn.slots(), hours);
        String shown = ChatSlotCodec.hoursText(hours);
        turn.stage(ChatStage.ASSESS);
        turn.say(turn.editing() ? StageTexts.hoursUpdated(shown) : StageTexts.hoursOk(shown), shown);
    }

    private void setBaseLevel(Turn turn, Map<String, Object> body) {
        String level = str(body, "baseLevel");
        if (level == null || !ChatSlotCodec.baseLevelLabels().containsKey(level)) {
            throw new ChatApiException(400, "基础水平取值不正确");
        }
        ChatSlotCodec.putBaseLevel(turn.slots(), level);
        String label = ChatSlotCodec.baseLevelLabel(level);
        // v2：若该考试配置了诊断模块则进 DIAGNOSIS，否则直跳 MATERIAL（配置为空时等价原流程）
        turn.stage(nextAfterAssess(turn));
        turn.say(turn.editing() ? StageTexts.assessUpdated(label) : StageTexts.assessOk(label), label);
    }

    private void skipBaseLevel(Turn turn) {
        ChatSlotCodec.putBaseLevelSkipped(turn.slots(), true);
        turn.stage(nextAfterAssess(turn));
        turn.say(StageTexts.ASSESS_SKIPPED);
    }

    /** ASSESS 之后的下一阶段：仅当当前考试配置了诊断模块时进入 DIAGNOSIS，否则 MATERIAL */
    private ChatStage nextAfterAssess(Turn turn) {
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        ExamTypeService.ExamTypeConfig config = configOf(turn, profile);
        if (config != null && config.diagnosisModules() != null && !config.diagnosisModules().isEmpty()) {
            return ChatStage.DIAGNOSIS;
        }
        return ChatStage.MATERIAL;
    }

    private void setMaterial(Turn turn, Map<String, Object> body, boolean skip) {
        String defaultSyllabus = "";
        if (skip) {
            // v2：跳过时用配置声明的节级大纲作默认材料（无配置则保持空，等价原流程）
            defaultSyllabus = examTypes.defaultSyllabusText(configOf(turn,
                    profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()))),
                    ChatSlotCodec.subjects(turn.slots()));
            ChatSlotCodec.putMaterial(turn.slots(), defaultSyllabus);
        } else {
            String text = str(body, "referenceMaterial");
            if (text == null || text.isBlank()) {
                throw new ChatApiException(400, "内容不能为空（可选择跳过）");
            }
            if (text.length() > ChatSlotCodec.MATERIAL_MAX) {
                throw new ChatApiException(400, "教材目录最多 5000 字");
            }
            ChatSlotCodec.putMaterial(turn.slots(), text);
        }
        turn.stage(ChatStage.SUMMARY_CONFIRM);
        List<String> missing = ChatSlotCodec.validateRequiredSlots(turn.slots(), turn.examProfileJson());
        String head;
        if (skip) {
            head = defaultSyllabus.isEmpty() ? StageTexts.MATERIAL_SKIP : StageTexts.MATERIAL_DEFAULT_USED;
        } else {
            head = StageTexts.materialOk(ChatSlotCodec.material(turn.slots()) == null
                    ? 0 : ChatSlotCodec.material(turn.slots()).length());
        }
        turn.say(head + "\n" + StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing)));
    }

    /* ------------------------------ EXAM_PROFILE ------------------------------ */

    private void setExamFields(Turn turn, Map<String, Object> body) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        Map<String, String> values = new LinkedHashMap<>();
        if (body.get("fields") instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    values.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        }
        if (values.isEmpty()) {
            throw new ChatApiException(400, "请至少填写一个字段");
        }
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        profiles.withFields(profile, values);

        ExamTypeService.ExamTypeConfig config = configOf(turn, profile);
        if (config == null) {
            throw new ChatApiException(400, "考试类型未配置，请重新选择目标类型");
        }
        profile.getFields().putIfAbsent("examCode", config.examCode());
        turn.setExamProfileJson(profiles.write(profile));
        ChatSlotCodec.putExamView(turn.slots(), ExamTypeService.viewPayload(
                config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields())));

        turn.stage(ChatStage.EXAM_PROFILE);
        List<String> missing = examTypes.missingFields(config, profile.getFields());
        turn.say(missing.isEmpty()
                ? StageTexts.EXAM_PROFILE_SUBJECTS_ASK
                : StageTexts.examProfileAsk(missing));
    }

    private void acceptExamSubjects(Turn turn) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        if (subjectNames(profile).isEmpty()) {
            throw new ChatApiException(400, "还没有可确认的科目，请先输入科目");
        }
        profiles.acceptAll(profile);
        turn.setExamProfileJson(profiles.write(profile));

        // 投影唯一写入时机：accepted=true → slots.subjects
        ChatSlotCodec.putSubjects(turn.slots(), profile.acceptedNames());
        turn.stage(ChatStage.SUBJECT_CONFIRM);

        String joined = String.join(" / ", profile.acceptedNames());
        turn.say(turn.editing() ? StageTexts.subjectUpdated(joined) : StageTexts.examSubjectsAccepted(joined), joined);
    }

    private void editExamSubjects(Turn turn, boolean reject) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        profiles.clearSubjects(profile);
        turn.setExamProfileJson(profiles.write(profile));
        ChatSlotCodec.clearSubjects(turn.slots());
        turn.stage(ChatStage.EXAM_PROFILE);
        turn.say(reject ? StageTexts.EXAM_SUBJECTS_REJECTED : StageTexts.EXAM_PROFILE_SUBJECTS_ASK);
    }

    private ExamTypeService.ExamTypeConfig configOf(Turn turn, ExamProfile profile) {
        String examCode = profile.getFields().get("examCode");
        if (examCode == null || examCode.isBlank()) {
            String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                    + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
            examCode = examTypes.resolveExamCode(ChatSlotCodec.goalType(turn.slots()), hint);
        }
        return examTypes.get(examCode);
    }

    /* ------------------------------ v2 EXAM 专属维度 / 诊断 ------------------------------ */

    /** 写入 EXAM 专属维度（选项值由前端按 exam_type_config.dimensions 渲染后回传） */
    private void setExamDimensions(Turn turn, Map<String, Object> body) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        ExamTypeService.ExamTypeConfig config = configOf(turn, profile);
        if (config == null) {
            throw new ChatApiException(400, "考试类型未配置，请重新选择目标类型");
        }

        boolean wrote = false;
        // 维度键以配置声明为准（教资 4 项 / CET 2 项）；配置为空时回退固定 4 项，保证旧数据可提交
        List<String> declared = config.dimensions() == null ? List.of()
                : config.dimensions().stream().map(ExamTypeService.Dimension::key).toList();
        List<String> keys = declared.isEmpty()
                ? List.of(ChatSlotCodec.STAGE, ChatSlotCodec.EXAM_SCOPE,
                ChatSlotCodec.PASSED_SUBJECTS, ChatSlotCodec.INTENSITY)
                : declared;
        for (String key : keys) {
            String value = str(body, key);
            if (value != null) {
                wrote |= dimensionFlow.write(key, value, turn.slots(), profile.getFields());
            }
        }
        if (!wrote) {
            throw new ChatApiException(400, "请先在下方选择该项");
        }

        // 备考段仅支持笔试：面试/全流程礼貌拒绝，清掉该值并重问，不推进
        if (!ExamDimensionFlow.scopeSupported(ChatSlotCodec.examScope(turn.slots()))) {
            ChatSlotCodec.putExamScope(turn.slots(), "");
            turn.setExamProfileJson(profiles.write(profile));
            turn.stage(ChatStage.EXAM_PROFILE);
            refreshView(turn, config, profile, dimensionFlow.next(config, turn.slots(), profile.getFields()));
            turn.say(StageTexts.EXAM_SCOPE_UNSUPPORTED);
            return;
        }

        // 已过科目覆盖全部科目：清掉该值并重问，不推进（空科目计划不允许生成）
        if (passedCoversAll(config, profile, turn.slots())) {
            ChatSlotCodec.putPassedSubjects(turn.slots(), "");
            turn.setExamProfileJson(profiles.write(profile));
            turn.stage(ChatStage.EXAM_PROFILE);
            refreshView(turn, config, profile, dimensionFlow.next(config, turn.slots(), profile.getFields()));
            turn.say(StageTexts.PASSED_COVERS_ALL);
            return;
        }

        turn.setExamProfileJson(profiles.write(profile));
        turn.stage(ChatStage.EXAM_PROFILE);
        ExamDimensionFlow.Pending next = dimensionFlow.next(config, turn.slots(), profile.getFields());
        if (next != null) {
            refreshView(turn, config, profile, next);
            turn.say(dimensionFlow.askText(next));
            return;
        }
        // 维度齐：进入科目输入/确认（与 ExamProfileHandler 的收尾保持一致）
        refreshView(turn, config, profile, null);
        if (!profile.hasSubjects()) {
            turn.say(StageTexts.EXAM_PROFILE_SUBJECTS_ASK);
        } else {
            turn.say(StageTexts.examProfileConfirm(String.join(" / ", subjectNames(profile))));
        }
    }

    /** 已过科目是否覆盖本科目全集（全集与维度选项同源：按学段收敛后的建议清单；无全集配置的考试不拦截） */
    private boolean passedCoversAll(ExamTypeService.ExamTypeConfig config, ExamProfile profile,
                                    Map<String, Object> slots) {
        String passed = ChatSlotCodec.passedSubjects(slots);
        if (passed == null || passed.isBlank()) {
            return false;
        }
        List<String> all = examTypes.subjectSuggestion(config, profile.getFields());
        if (all == null || all.isEmpty()) {
            return false;
        }
        return ChatSlotCodec.subjectsExcludingPassed(all, passed).isEmpty();
    }

    /** 维度问答后刷新 _examView（含待问维度），保证快照恢复时前端仍能渲染当前问句 */
    private void refreshView(Turn turn, ExamTypeService.ExamTypeConfig config, ExamProfile profile,
                             ExamDimensionFlow.Pending pending) {
        Map<String, Object> payload = ExamTypeService.viewPayload(
                config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields()));
        if (pending != null) {
            payload.put("pendingDimension", dimensionFlow.viewPending(pending));
        }
        ChatSlotCodec.putExamView(turn.slots(), payload);
    }

    /** 写入分模块自评并推进到 MATERIAL */
    private void setDiagnosis(Turn turn, Map<String, Object> body) {
        requireStage(turn, ChatStage.DIAGNOSIS);
        ChatSlotCodec.putModuleDiagnosis(turn.slots(), str(body, "moduleDiagnosis"));
        turn.stage(ChatStage.MATERIAL);
        turn.say(StageTexts.DIAGNOSIS_DONE);
    }

    private static List<String> subjectNames(ExamProfile profile) {
        List<String> names = new ArrayList<>();
        if (profile.getSubjects() != null) {
            for (com.timeplanner.plan.chat.dto.ExamSubject subject : profile.getSubjects()) {
                if (subject != null && subject.getName() != null && !subject.getName().isBlank()) {
                    names.add(subject.getName());
                }
            }
        }
        return names;
    }

    private static void requireStage(Turn turn, ChatStage expected) {
        if (turn.stage() != expected) {
            throw new ChatApiException(400, "当前步骤不支持该操作");
        }
    }

    /* ------------------------------ 摘要回跳 ------------------------------ */

    private void gotoSlot(Turn turn, Map<String, Object> body) {
        String field = str(body, "field");
        ChatStage target = switch (field == null ? "" : field) {
            case ChatSlotCodec.GOAL_TYPE -> ChatStage.GOAL_TYPE;
            case ChatSlotCodec.TITLE, ChatSlotCodec.GOAL_DETAIL -> ChatStage.GOAL_DETAIL;
            case ChatSlotCodec.SUBJECTS -> hasProfile(turn)
                    ? ChatStage.EXAM_PROFILE : ChatStage.SUBJECT_CONFIRM;
            case ChatSlotCodec.DEADLINE -> ChatStage.DEADLINE;
            case ChatSlotCodec.WEEKLY_HOURS -> ChatStage.HABIT;
            case ChatSlotCodec.BASE_LEVEL -> ChatStage.ASSESS;
            case ChatSlotCodec.MATERIAL -> ChatStage.MATERIAL;
            default -> throw new ChatApiException(400, "不支持修改的字段：" + field);
        };

        ChatSlotCodec.setReturnSummary(turn.slots(), true);
        turn.suppressJump();
        turn.stage(target);
        String name = ChatSlotCodec.FIELD_NAMES.getOrDefault(field, field);
        turn.say(StageTexts.gotoSlot(name, hintOf(target)));
    }

    private static boolean hasProfile(Turn turn) {
        return turn.examProfileJson() != null && !turn.examProfileJson().isBlank();
    }

    private static String hintOf(ChatStage stage) {
        return switch (stage) {
            case GOAL_TYPE -> "点一个最接近的类型就行。";
            case GOAL_DETAIL -> "把新的目标详情发给我就行。";
            case EXAM_PROFILE -> "补充考试信息，或重新输入科目后再确认。";
            case SUBJECT_CONFIRM -> "在下方增删改后点「确认科目」。";
            case DEADLINE -> "给我一个新的日期，例如 2027-06-15。";
            case HABIT -> "告诉我每周大概多少小时，例如「每周 14 小时」。";
            case ASSESS -> "在下方选一档基础水平，或选择跳过。";
            case MATERIAL -> "粘贴新的目录，或点「跳过这一步」。";
            default -> "";
        };
    }

    /* ------------------------------ 工具 ------------------------------ */

    private static String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static BigDecimal decimal(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
