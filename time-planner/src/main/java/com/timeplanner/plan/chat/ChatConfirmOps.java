package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatPendingConfirm;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 确定性控件提交（POST confirm）：零 LLM，全部规则校验
 *
 * 幂等语义：每个 op 都是"赋值"而非"累加"，重复提交只会在同一版本上竞争 CAS，
 * 第二次必然 409 → 前端重绘即见已生效结果（《B1 方案》§5 confirm 契约）。
 */
public final class ChatConfirmOps {

    private ChatConfirmOps() {
    }

    public static void apply(Turn turn, String opKind, Map<String, Object> payload) {
        Map<String, Object> body = payload == null ? Map.of() : payload;
        switch (opKind) {
            case "SET_GOAL_TYPE" -> setGoalType(turn, body);
            case "SET_SUBJECTS" -> setSubjects(turn, body);
            case "ACCEPT_DEADLINE" -> acceptDeadline(turn);
            case "SET_DEADLINE" -> setDeadline(turn, body);
            case "SET_HOURS" -> setHours(turn, body);
            case "SET_BASE_LEVEL" -> setBaseLevel(turn, body);
            case "SET_MATERIAL" -> setMaterial(turn, body, false);
            case "SKIP_MATERIAL" -> setMaterial(turn, body, true);
            case "GOTO_SLOT" -> gotoSlot(turn, body);
            default -> throw new ChatApiException(400, "未支持的操作：" + opKind);
        }
    }

    /* ------------------------------ 各操作 ------------------------------ */

    private static void setGoalType(Turn turn, Map<String, Object> body) {
        String code = str(body, "goalType");
        if (!"EXAM".equalsIgnoreCase(code) && !"SKILL".equalsIgnoreCase(code)) {
            throw new ChatApiException(400, "目标类型取值不正确");
        }
        String label = str(body, "goalTypeLabel");
        ChatSlotCodec.putGoalType(turn.slots(), code, label == null || label.isBlank()
                ? ("EXAM".equalsIgnoreCase(code) ? "升学考试" : "其他学习目标") : label);

        String shown = ChatSlotCodec.goalTypeLabel(turn.slots());
        turn.stage(ChatStage.GOAL_DETAIL);
        turn.say(turn.editing() ? StageTexts.goalTypeUpdated(shown) : StageTexts.goalTypeOk(shown), shown);
    }

    private static void setSubjects(Turn turn, Map<String, Object> body) {
        List<String> raw = new ArrayList<>();
        Object v = body.get("subjects");
        if (v instanceof List<?> l) {
            for (Object o : l) {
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

    private static void acceptDeadline(Turn turn) {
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

    private static void setDeadline(Turn turn, Map<String, Object> body) {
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

    private static void setHours(Turn turn, Map<String, Object> body) {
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

    private static void setBaseLevel(Turn turn, Map<String, Object> body) {
        String level = str(body, "baseLevel");
        if (level == null || !ChatSlotCodec.baseLevelLabels().containsKey(level)) {
            throw new ChatApiException(400, "基础水平取值不正确");
        }
        ChatSlotCodec.putBaseLevel(turn.slots(), level);
        String label = ChatSlotCodec.baseLevelLabel(level);
        turn.stage(ChatStage.MATERIAL);
        turn.say(turn.editing() ? StageTexts.assessUpdated(label) : StageTexts.assessOk(label), label);
    }

    private static void setMaterial(Turn turn, Map<String, Object> body, boolean skip) {
        if (skip) {
            ChatSlotCodec.putMaterial(turn.slots(), "");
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
        List<String> missing = ChatSlotCodec.validateRequiredSlots(turn.slots());
        String head = skip ? StageTexts.MATERIAL_SKIP
                : StageTexts.materialOk(ChatSlotCodec.material(turn.slots()) == null
                ? 0 : ChatSlotCodec.material(turn.slots()).length());
        turn.say(head + "\n" + StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing)));
    }

    private static void gotoSlot(Turn turn, Map<String, Object> body) {
        String field = str(body, "field");
        ChatStage target = switch (field == null ? "" : field) {
            case ChatSlotCodec.GOAL_TYPE -> ChatStage.GOAL_TYPE;
            case ChatSlotCodec.TITLE, ChatSlotCodec.GOAL_DETAIL -> ChatStage.GOAL_DETAIL;
            case ChatSlotCodec.SUBJECTS -> ChatStage.SUBJECT_CONFIRM;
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

    private static String hintOf(ChatStage stage) {
        return switch (stage) {
            case GOAL_TYPE -> "点一个最接近的类型就行。";
            case GOAL_DETAIL -> "把新的目标详情发给我就行。";
            case SUBJECT_CONFIRM -> "在下方增删改后点「确认科目」。";
            case DEADLINE -> "给我一个新的日期，例如 2027-06-15。";
            case HABIT -> "告诉我每周大概多少小时，例如「每周 14 小时」。";
            case ASSESS -> "在下方选一档基础水平。";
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
