package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatOption;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.dto.ChatView;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段 → 结构化控件（与前端 chatText.js 的 FALLBACK_VIEW 同构）
 * control 闭集扩展：GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST / EXAM_PROFILE_INPUT / EXAM_PROFILE_CONFIRM
 */
public final class ChatViews {

    private ChatViews() {
    }

    public static final int TEXT_MAX = 2000;

    /** 四类目标大类（用户点选即权威输入） */
    public static final List<ChatOption> GOAL_TYPE_OPTIONS = List.of(
            ChatOption.of("POSTGRAD", "考研", "目标院校 / 专业 + 初试科目"),
            ChatOption.of("CIVIL", "考公", "国考 / 省考 / 选调"),
            ChatOption.of("CERT", "资格证书", "教资 / 四六级 / 普通话 / 计算机二级 / 法考"),
            ChatOption.of("OTHER", "其他学习目标", "技能练习 / 自我提升"));

    public static final List<ChatOption> BASE_LEVEL_OPTIONS = List.of(
            ChatOption.of("ZERO", "零基础", "从未系统学过，需要从概念讲起"),
            ChatOption.of("BASIC", "入门基础", "了解大框架，题目做得不多"),
            ChatOption.of("INTERMEDIATE", "中等水平", "基础题稳定，难题不稳"),
            ChatOption.of("ADVANCED", "扎实进阶", "主要补薄弱环节与提速"),
            ChatOption.of("UNKNOWN", "不确定 / 跳过", "先不填，系统从基础内容开始安排"));

    private static final List<String> QUICK_HOURS = List.of("8", "14", "21");

    public static ChatView of(ChatStage stage) {
        return of(stage, Map.of(), null);
    }

    public static ChatView of(ChatStage stage, Map<String, Object> slots, String examProfileJson) {
        if (stage == null) {
            return ChatView.none();
        }
        return switch (stage) {
            case IDLE, GOAL_TYPE -> goalTypeView(slots);
            case GOAL_DETAIL -> withPlaceholder(ChatView.none(),
                    "例如：想考华南师范大学的学科教学（数学），希望一次上岸", TEXT_MAX);
            case SUBJECT_INFER -> ChatView.none();
            case EXAM_PROFILE -> examProfileView(slots, examProfileJson);
            case SUBJECT_CONFIRM -> withPlaceholder(ChatView.subjectEditor(),
                    "也可以直接输入要增删的科目", TEXT_MAX);
            case DEADLINE -> withPlaceholder(ChatView.datePicker(),
                    "例如：2027年12月 / 2027-12-20", TEXT_MAX);
            case HABIT -> withPlaceholder(
                    ChatView.number("小时/周", ChatSlotCodec.HOURS_MIN, ChatSlotCodec.HOURS_MAX,
                            new BigDecimal("0.5"), QUICK_HOURS),
                    "例如：每周 14 小时 / 每天 2 小时", TEXT_MAX);
            case ASSESS -> withPlaceholder(assessView(slots),
                    "也可以用自己的话描述基础情况", TEXT_MAX);
            case DIAGNOSIS -> diagnosisView(slots);
            case MATERIAL -> withPlaceholder(
                    ChatView.textarea(ChatSlotCodec.MATERIAL_MAX, true),
                    "粘贴教材目录或考纲要点（可跳过）", ChatSlotCodec.MATERIAL_MAX);
            case SUMMARY_CONFIRM -> withPlaceholder(ChatView.summary(),
                    "需要改哪一项，也可以直接说", TEXT_MAX);
            case GENERATING -> ChatView.none();
        };
    }

    /** ASSESS：SKILL 先问练习频率（跳过考试配置分支），再问基础水平；EXAM 不变 */
    private static ChatView assessView(Map<String, Object> slots) {
        boolean skill = isSkillScene(slots);
        if (skill && ChatSlotCodec.practiceFrequency(slots) == null) {
            ChatView view = ChatView.choiceList(StageTexts.PRACTICE_FREQUENCY_OPTIONS.stream()
                    .map(opt -> ChatOption.of(opt, opt, "按此节奏切分练习任务"))
                    .toList());
            view.setControl("CHOICE_LIST");
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("mode", "PRACTICE_FREQUENCY");
            payload.put("options", StageTexts.PRACTICE_FREQUENCY_OPTIONS);
            view.setPayload(payload);
            return withPlaceholder(view, "也可以直接说，如「每天练 30 分钟」", TEXT_MAX);
        }
        return ChatView.choiceList(BASE_LEVEL_OPTIONS);
    }

    /** 技能场景判定：OTHER 与旧值 SKILL 都映射到生成场景 SKILL */
    private static boolean isSkillScene(Map<String, Object> slots) {
        GoalType type = GoalType.parseOrNull(ChatSlotCodec.goalType(slots));
        return type != null && "SKILL".equals(type.toPlanGoalType());
    }

    /** 四卡片 / LLM 候选卡 */
    private static ChatView goalTypeView(Map<String, Object> slots) {
        List<Map<String, Object>> suggest = ChatSlotCodec.goalSuggest(slots);
        if (!suggest.isEmpty()) {
            List<ChatOption> options = new ArrayList<>();
            for (Map<String, Object> item : suggest) {
                double confidence = item.get("confidence") instanceof Number n ? n.doubleValue() : 0;
                String label = String.valueOf(item.getOrDefault("label", ""));
                options.add(ChatOption.of(String.valueOf(item.get("goalType")),
                        label + "（" + Math.round(confidence * 100) + "%）",
                        String.valueOf(item.getOrDefault("reason", ""))));
            }
            ChatView view = ChatView.chips(options);
            view.setControl("GOAL_TYPE_SUGGEST");
            return withPlaceholder(view, "也可以直接输入你的目标", TEXT_MAX);
        }
        ChatView view = ChatView.chips(GOAL_TYPE_OPTIONS);
        view.setControl("GOAL_TYPE_CHOICE");
        return withPlaceholder(view, "也可以直接输入，如「考研，华南师范大学学科教学数学」", TEXT_MAX);
    }

    /** EXAM_PROFILE：字段未齐 → 输入卡；科目未填 → 科目输入；都有 → 确认卡 */
    @SuppressWarnings("unchecked")
    private static ChatView examProfileView(Map<String, Object> slots, String examProfileJson) {
        Map<String, Object> payload = ChatSlotCodec.examView(slots);
        ChatView view = new ChatView();
        if (payload == null) {
            view.setControl("EXAM_PROFILE_INPUT");
            view.setPayload(new LinkedHashMap<>());
            return view;
        }
        Map<String, Object> copy = new LinkedHashMap<>(payload);

        // v2：配置声明了待问维度 → 该维度优先（选项在 payload.pendingDimension.options，前端据此渲染）
        if (copy.get("pendingDimension") instanceof Map<?, ?>) {
            copy.put("mode", "DIMENSION");
            view.setControl("EXAM_PROFILE_INPUT");
            view.setPayload(copy);
            return withPlaceholder(view, "在下方选择该项，或直接输入", TEXT_MAX);
        }

        List<Map<String, Object>> fields = copy.get("fields") instanceof List<?> list
                ? (List<Map<String, Object>>) list : List.of();
        boolean fieldsIncomplete = fields.stream().anyMatch(item -> {
            Object value = item.get("value");
            return value == null || String.valueOf(value).isBlank();
        });

        List<Map<String, Object>> subjects = subjectsOf(examProfileJson);
        if (fieldsIncomplete) {
            copy.put("mode", "FIELDS");
            view.setControl("EXAM_PROFILE_INPUT");
        } else if (subjects.isEmpty()) {
            copy.put("mode", "SUBJECTS");
            view.setControl("EXAM_PROFILE_INPUT");
        } else {
            copy.put("mode", "CONFIRM");
            copy.put("subjects", subjects);
            view.setControl("EXAM_PROFILE_CONFIRM");
        }
        view.setPayload(copy);
        return withPlaceholder(view, "补充考试信息，或输入科目", TEXT_MAX);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> subjectsOf(String examProfileJson) {
        if (examProfileJson == null || examProfileJson.isBlank()) {
            return List.of();
        }
        Map<String, Object> profile = ChatJson.readMap(examProfileJson);
        if (profile == null || !(profile.get("subjects") instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("name", map.get("name"));
                one.put("accepted", map.get("accepted"));
                one.put("sourceStatus", map.get("sourceStatus"));
                out.add(one);
            }
        }
        return out;
    }

    /**
     * DIAGNOSIS（v2）：从 examView 载荷取 diagnosisModules 渲染网格；
     * 配置为空时本阶段不会被路由进入（ASSESS 直跳 MATERIAL），此处返回 none 兜底。
     */
    @SuppressWarnings("unchecked")
    private static ChatView diagnosisView(Map<String, Object> slots) {
        Map<String, Object> examView = ChatSlotCodec.examView(slots);
        if (examView != null && examView.get("diagnosisModules") instanceof List<?> list && !list.isEmpty()) {
            List<ChatOption> options = new ArrayList<>();
            for (Object m : list) {
                String name = String.valueOf(m);
                options.add(ChatOption.of(name, name, "选择该模块的掌握程度"));
            }
            ChatView view = ChatView.choiceList(options);
            view.setControl("DIAGNOSIS_GRID");
            // 网格载荷：模块清单 + 三态取值 + 已选（断线重连回显），前端按此渲染，不硬编码状态
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("modules", list);
            payload.put("states", StageTexts.DIAGNOSIS_STATES);
            payload.put("selected", ChatSlotCodec.moduleDiagnosis(slots));
            view.setPayload(payload);
            return withPlaceholder(view, "对每个模块选择掌握程度，或直接描述", TEXT_MAX);
        }
        return ChatView.none();
    }

    private static ChatView withPlaceholder(ChatView view, String placeholder, int maxLength) {
        view.setPlaceholder(placeholder);
        view.setMaxLength(maxLength);
        return view;
    }
}
