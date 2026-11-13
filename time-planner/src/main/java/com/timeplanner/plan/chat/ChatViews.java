package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatOption;
import com.timeplanner.plan.chat.dto.ChatView;
import com.timeplanner.plan.chat.stage.ChatStage;

import java.math.BigDecimal;
import java.util.List;

/**
 * 阶段 → 结构化控件（与前端 chatText.js 的 FALLBACK_VIEW 同构）
 * 后端下发 view 后，前端不再走兜底；唯一闭集：CHIPS/CHOICE_LIST/SUBJECT_EDITOR/DATE_PICKER/NUMBER/TEXTAREA/SUMMARY/NONE
 */
public final class ChatViews {

    private ChatViews() {
    }

    public static final int TEXT_MAX = 2000;

    public static final List<ChatOption> GOAL_TYPE_OPTIONS = List.of(
            ChatOption.goal("升学考试", "EXAM", "考研 / 保研 / 专升本"),
            ChatOption.goal("考公 / 考编", "EXAM", "公务员 / 事业单位 / 选调"),
            ChatOption.goal("四六级 / 语言考试", "EXAM", "四六级 / 雅思 / 托福"),
            ChatOption.goal("资格证书", "SKILL", "教资 / 执医 / 技能认证"),
            ChatOption.goal("其他学习目标", "SKILL", "技能练习 / 自我提升"));

    public static final List<ChatOption> BASE_LEVEL_OPTIONS = List.of(
            ChatOption.of("ZERO", "零基础", "从未系统学过，需要从概念讲起"),
            ChatOption.of("BASIC", "入门基础", "了解大框架，题目做得不多"),
            ChatOption.of("INTERMEDIATE", "中等水平", "基础题稳定，难题不稳"),
            ChatOption.of("ADVANCED", "扎实进阶", "主要补薄弱环节与提速"));

    private static final List<String> QUICK_HOURS = List.of("8", "14", "21");

    public static ChatView of(ChatStage stage) {
        if (stage == null) {
            return ChatView.none();
        }
        return switch (stage) {
            case IDLE, GOAL_TYPE -> withPlaceholder(
                    ChatView.chips(GOAL_TYPE_OPTIONS),
                    "也可以直接输入，如「考研，华南师范大学学科教学数学」", TEXT_MAX);
            case GOAL_DETAIL -> withPlaceholder(ChatView.none(),
                    "例如：想考华南师范大学的学科教学（数学），希望一次上岸", TEXT_MAX);
            case SUBJECT_INFER -> ChatView.none();
            case SUBJECT_CONFIRM -> withPlaceholder(ChatView.subjectEditor(),
                    "也可以直接输入要增删的科目", TEXT_MAX);
            case DEADLINE -> withPlaceholder(ChatView.datePicker(),
                    "例如：2027年12月 / 2027-12-20", TEXT_MAX);
            case HABIT -> withPlaceholder(
                    ChatView.number("小时/周", ChatSlotCodec.HOURS_MIN, ChatSlotCodec.HOURS_MAX,
                            new BigDecimal("0.5"), QUICK_HOURS),
                    "例如：每周 14 小时 / 每天 2 小时", TEXT_MAX);
            case ASSESS -> withPlaceholder(ChatView.choiceList(BASE_LEVEL_OPTIONS),
                    "也可以用自己的话描述基础情况", TEXT_MAX);
            case MATERIAL -> withPlaceholder(
                    ChatView.textarea(ChatSlotCodec.MATERIAL_MAX, true),
                    "粘贴教材目录或考纲要点（可跳过）", ChatSlotCodec.MATERIAL_MAX);
            case SUMMARY_CONFIRM -> withPlaceholder(ChatView.summary(),
                    "需要改哪一项，也可以直接说", TEXT_MAX);
            case GENERATING -> ChatView.none();
        };
    }

    private static ChatView withPlaceholder(ChatView view, String placeholder, int maxLength) {
        view.setPlaceholder(placeholder);
        view.setMaxLength(maxLength);
        return view;
    }
}
