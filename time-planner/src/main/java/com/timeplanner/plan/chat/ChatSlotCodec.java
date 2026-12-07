package com.timeplanner.plan.chat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.dto.ChatPendingConfirm;
import com.timeplanner.plan.chat.enums.GoalType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 槽位编解码与统一校验（《B1 方案》§1.2 / §4.1）
 *
 * 红线：
 * 1. 必填校验只有这一份实现（validateRequiredSlots），SUMMARY 渲染与 generate 共用；
 * 2. slots JSON 带 _v 版本号 + 白名单 + 类型/长度/枚举校验，旧版本或脏数据不会把会话带崩；
 * 3. 数值换算（每天 → 每周）与范围判定在代码里做，LLM 只给 amount + unit。
 */
public final class ChatSlotCodec {

    /** 当前 slots schema 版本 */
    public static final int SCHEMA_VERSION = 1;

    public static final String K_VERSION = "_v";
    public static final String K_PENDING = "_pendingConfirm";
    public static final String K_RETURN_SUMMARY = "_returnSummary";

    public static final String GOAL_TYPE = "goalType";
    public static final String GOAL_TYPE_LABEL = "goalTypeLabel";
    public static final String TITLE = "title";
    public static final String GOAL_DETAIL = "goalDetail";
    public static final String SUBJECTS = "subjects";
    public static final String DEADLINE = "deadline";
    public static final String WEEKLY_HOURS = "weeklyHours";
    public static final String BASE_LEVEL = "baseLevel";
    public static final String MATERIAL = "referenceMaterial";

    // ===== 模块 D v2 第一波：EXAM 专属维度槽位（配置声明驱动，教资行由第二波补种子） =====
    public static final String STAGE = "stage";                  // 学段：幼儿园/小学/初中/高中
    public static final String EXAM_SCOPE = "examScope";         // 备考段：v2 固定笔试
    public static final String PASSED_SUBJECTS = "passedSubjects"; // 已过科目（逗号分隔，可为空）
    public static final String INTENSITY = "intensity";          // 目标强度 + 保底科目勾选
    public static final String MODULE_DIAGNOSIS = "moduleDiagnosis"; // 分模块自评（模块名:状态 列表）

    // ===== 模块 D v2 第三波：SKILL 专属维度槽位（跳过考试配置分支，模板占位符 {practiceFrequency}） =====
    public static final String PRACTICE_FREQUENCY = "practiceFrequency"; // 练习频率：每日/隔日/周末集中

    // ===== 模块 D v2 第四波：配置声明的其它维度（如 CET 的历史成绩），键值全部由 exam_type_config 决定 =====
    /** 非固定维度槽位的统一容器：{维度key: 选项值}，落库时并入 exam_dimensions */
    public static final String K_DIMS = "_dims";
    public static final int DIMS_MAX = 8;
    public static final int DIM_VALUE_MAX = 200;

    public static final int STAGE_MAX = 50;
    public static final int EXAM_SCOPE_MAX = 50;
    public static final int PASSED_SUBJECTS_MAX = 200;
    public static final int INTENSITY_MAX = 200;
    public static final int MODULE_DIAGNOSIS_MAX = 500;
    public static final int PRACTICE_FREQUENCY_MAX = 20;

    public static final String BASE_LEVEL_SKIPPED = "baseLevelSkipped";
    public static final String K_GOAL_SUGGEST = "_goalTypeSuggest";
    public static final String K_EXAM_VIEW = "_examView";
    /** 投影不一致的合成缺失项（不是真实槽位） */
    public static final String EXAM_PROJECTION = "EXAM_PROJECTION";

    /** 生成必填六项（顺序即提示顺序） */
    public static final List<String> REQUIRED = List.of(
            GOAL_TYPE, TITLE, SUBJECTS, DEADLINE, WEEKLY_HOURS, BASE_LEVEL);

    /** 字段中文名（缺失清单 / 摘要 / GOTO 提示共用） */
    public static final Map<String, String> FIELD_NAMES = Map.ofEntries(
            Map.entry(GOAL_TYPE, "目标类型"),
            Map.entry(TITLE, "计划名称"),
            Map.entry(SUBJECTS, "备考科目"),
            Map.entry(DEADLINE, "考试日期"),
            Map.entry(WEEKLY_HOURS, "每周投入"),
            Map.entry(BASE_LEVEL, "基础水平"),
            Map.entry(GOAL_DETAIL, "目标详情"),
            Map.entry(MATERIAL, "教材目录"),
            Map.entry(BASE_LEVEL_SKIPPED, "基础水平（已跳过）"),
            Map.entry(EXAM_PROJECTION, "科目确认"),
            Map.entry(STAGE, "学段"),
            Map.entry(EXAM_SCOPE, "备考段"),
            Map.entry(PASSED_SUBJECTS, "已过科目"),
            Map.entry(INTENSITY, "目标强度"),
            Map.entry(MODULE_DIAGNOSIS, "分模块自评"),
            Map.entry(PRACTICE_FREQUENCY, "练习频率"));

    public static final BigDecimal HOURS_MIN = new BigDecimal("0.5");
    public static final BigDecimal HOURS_MAX = new BigDecimal("70");

    public static final int TITLE_MAX = 100;
    public static final int DETAIL_MAX = 200;
    public static final int SUBJECT_MAX = 50;
    public static final int SUBJECT_COUNT_MAX = 12;
    public static final int MATERIAL_MAX = 5000;

    private static final Set<String> ALLOWED = Set.of(
            GOAL_TYPE, GOAL_TYPE_LABEL, TITLE, GOAL_DETAIL, SUBJECTS, DEADLINE,
            WEEKLY_HOURS, BASE_LEVEL, MATERIAL, K_VERSION, K_PENDING, K_RETURN_SUMMARY,
            BASE_LEVEL_SKIPPED, K_GOAL_SUGGEST, K_EXAM_VIEW, K_DIMS,
            STAGE, EXAM_SCOPE, PASSED_SUBJECTS, INTENSITY, MODULE_DIAGNOSIS, PRACTICE_FREQUENCY);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ChatSlotCodec() {
    }

    /* ------------------------------ 编解码 ------------------------------ */

    public static Map<String, Object> empty() {
        Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(K_VERSION, SCHEMA_VERSION);
        return slots;
    }

    /** 解析 + 清洗：未知键丢弃，非法值丢弃，_v 缺失/超前按空槽位处理（可恢复，不抛异常） */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return empty();
        }
        Map<String, Object> raw;
        try {
            raw = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return empty();
        }
        int version = raw.get(K_VERSION) instanceof Number n ? n.intValue() : SCHEMA_VERSION;
        if (version > SCHEMA_VERSION) {
            // 未来版本的数据不做猜测性解释，按空槽位重新收集
            return empty();
        }
        Map<String, Object> slots = empty();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (!ALLOWED.contains(e.getKey()) || K_VERSION.equals(e.getKey())) {
                continue;
            }
            Object v = e.getValue();
            if (v == null) {
                continue;
            }
            switch (e.getKey()) {
                case GOAL_TYPE -> {
                    GoalType type = GoalType.parseOrNull(String.valueOf(v));
                    if (type != null) {
                        slots.put(GOAL_TYPE, type.code());
                    }
                }
                case GOAL_TYPE_LABEL -> putTrimmed(slots, GOAL_TYPE_LABEL, v, 20);
                case TITLE -> putTrimmed(slots, TITLE, v, TITLE_MAX);
                case GOAL_DETAIL -> putTrimmed(slots, GOAL_DETAIL, v, DETAIL_MAX);
                case SUBJECTS -> {
                    List<String> list = normalizeSubjects(v instanceof List<?> l ? (List<Object>) l : null);
                    if (!list.isEmpty()) {
                        slots.put(SUBJECTS, list);
                    }
                }
                case DEADLINE -> {
                    LocalDate d = parseIso(String.valueOf(v));
                    if (d != null) {
                        slots.put(DEADLINE, d.toString());
                    }
                }
                case WEEKLY_HOURS -> {
                    BigDecimal h = toDecimal(v);
                    if (h != null && validHours(h)) {
                        slots.put(WEEKLY_HOURS, h.stripTrailingZeros().toPlainString());
                    }
                }
                case BASE_LEVEL -> {
                    String s = String.valueOf(v).trim().toUpperCase();
                    if (baseLevelLabels().containsKey(s)) {
                        slots.put(BASE_LEVEL, s);
                    }
                }
                case BASE_LEVEL_SKIPPED -> {
                    if (Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v))) {
                        slots.put(BASE_LEVEL_SKIPPED, true);
                    }
                }
                case K_GOAL_SUGGEST -> {
                    List<Map<String, Object>> list = sanitizeGoalSuggest(v);
                    if (!list.isEmpty()) {
                        slots.put(K_GOAL_SUGGEST, list);
                    }
                }
                case K_EXAM_VIEW -> {
                    if (v instanceof Map<?, ?> map) {
                        slots.put(K_EXAM_VIEW, map);
                    }
                }
                case STAGE -> putTrimmed(slots, STAGE, v, STAGE_MAX);
                case EXAM_SCOPE -> putTrimmed(slots, EXAM_SCOPE, v, EXAM_SCOPE_MAX);
                case PASSED_SUBJECTS -> putTrimmed(slots, PASSED_SUBJECTS, v, PASSED_SUBJECTS_MAX);
                case INTENSITY -> putTrimmed(slots, INTENSITY, v, INTENSITY_MAX);
                case MODULE_DIAGNOSIS -> putTrimmed(slots, MODULE_DIAGNOSIS, v, MODULE_DIAGNOSIS_MAX);
                case PRACTICE_FREQUENCY -> putTrimmed(slots, PRACTICE_FREQUENCY, v, PRACTICE_FREQUENCY_MAX);
                case K_DIMS -> {
                    Map<String, String> dims = sanitizeDims(v);
                    if (!dims.isEmpty()) {
                        slots.put(K_DIMS, dims);
                    }
                }
                case MATERIAL -> putTrimmed(slots, MATERIAL, v, MATERIAL_MAX);
                case K_RETURN_SUMMARY -> {
                    if (Boolean.TRUE.equals(v) || "true".equals(String.valueOf(v))) {
                        slots.put(K_RETURN_SUMMARY, true);
                    }
                }
                case K_PENDING -> {
                    ChatPendingConfirm p = toPending(v);
                    if (p != null) {
                        slots.put(K_PENDING, pendingToMap(p));
                    }
                }
                default -> {
                }
            }
        }
        return slots;
    }

    public static String toJson(Map<String, Object> slots) {
        try {
            return MAPPER.writeValueAsString(slots);
        } catch (Exception e) {
            throw new IllegalStateException("槽位序列化失败", e);
        }
    }

    /** 对外快照：隐去内部编辑标记，保留 _v 与业务槽位 */
    public static Map<String, Object> publicView(Map<String, Object> slots) {
        Map<String, Object> out = new LinkedHashMap<>(slots);
        out.remove(K_RETURN_SUMMARY);
        out.remove(K_PENDING);
        out.remove(K_GOAL_SUGGEST);
        out.remove(K_EXAM_VIEW);
        return out;
    }

    /* ------------------------------ 读取 ------------------------------ */

    public static String str(Map<String, Object> slots, String key) {
        Object v = slots.get(key);
        return v == null ? null : String.valueOf(v);
    }

    public static String goalType(Map<String, Object> slots) {
        return str(slots, GOAL_TYPE);
    }

    public static String goalTypeLabel(Map<String, Object> slots) {
        String label = str(slots, GOAL_TYPE_LABEL);
        if (label != null && !label.isBlank()) {
            return label;
        }
        GoalType type = GoalType.parseOrNull(goalType(slots));
        return type == null ? "其他学习目标" : type.label();
    }

    public static String title(Map<String, Object> slots) {
        return str(slots, TITLE);
    }

    public static String goalDetail(Map<String, Object> slots) {
        return str(slots, GOAL_DETAIL);
    }

    @SuppressWarnings("unchecked")
    public static List<String> subjects(Map<String, Object> slots) {
        Object v = slots.get(SUBJECTS);
        return v instanceof List<?> l ? (List<String>) l : List.of();
    }

    public static LocalDate deadline(Map<String, Object> slots) {
        return parseIso(str(slots, DEADLINE));
    }

    public static BigDecimal weeklyHours(Map<String, Object> slots) {
        return toDecimal(slots.get(WEEKLY_HOURS));
    }

    public static String baseLevel(Map<String, Object> slots) {
        return str(slots, BASE_LEVEL);
    }

    public static String material(Map<String, Object> slots) {
        return str(slots, MATERIAL);
    }

    // ===== v2 EXAM 专属维度读取（未配置时返回 null/空，不阻塞流程） =====
    public static String stage(Map<String, Object> slots) {
        return str(slots, STAGE);
    }

    public static String examScope(Map<String, Object> slots) {
        return str(slots, EXAM_SCOPE);
    }

    public static String passedSubjects(Map<String, Object> slots) {
        return str(slots, PASSED_SUBJECTS);
    }

    public static String intensity(Map<String, Object> slots) {
        return str(slots, INTENSITY);
    }

    public static String moduleDiagnosis(Map<String, Object> slots) {
        return str(slots, MODULE_DIAGNOSIS);
    }

    /**
     * 落库用维度键值（仅非空项）：写 study_plan.exam_dimensions。
     * 键与 PlanContext 的 5 个字段一一对应，新增维度在此追加。
     */
    public static Map<String, String> examDimensions(Map<String, Object> slots) {
        Map<String, String> dims = new LinkedHashMap<>();
        putIfPresent(dims, STAGE, str(slots, STAGE));
        putIfPresent(dims, EXAM_SCOPE, str(slots, EXAM_SCOPE));
        putIfPresent(dims, PASSED_SUBJECTS, str(slots, PASSED_SUBJECTS));
        putIfPresent(dims, INTENSITY, str(slots, INTENSITY));
        putIfPresent(dims, MODULE_DIAGNOSIS, str(slots, MODULE_DIAGNOSIS));
        putIfPresent(dims, PRACTICE_FREQUENCY, str(slots, PRACTICE_FREQUENCY));
        // 配置声明的其它维度（如 CET 历史成绩）：固定键优先，避免被同名覆盖
        extraDims(slots).forEach(dims::putIfAbsent);
        return dims;
    }

    /**
     * 配置声明的非固定维度值（键由 exam_type_config.dimensions 决定，代码不登记）。
     * 例：CET 的 history = "500~549"。
     */
    public static String extraDim(Map<String, Object> slots, String key) {
        return extraDims(slots).get(key);
    }

    /** 写非固定维度；空白即清除，值超长截断，容器最多 DIMS_MAX 项 */
    public static void putExtraDim(Map<String, Object> slots, String key, String value) {
        if (!validDimKey(key)) {
            return;
        }
        Map<String, String> dims = new LinkedHashMap<>(extraDims(slots));
        if (value == null || value.isBlank()) {
            dims.remove(key);
        } else {
            dims.put(key, cut(value.trim(), DIM_VALUE_MAX));
        }
        if (dims.isEmpty()) {
            slots.remove(K_DIMS);
        } else {
            slots.put(K_DIMS, dims);
        }
    }

    /** 读出统一容器（只保留合法键与字符串值），无则空表 */
    public static Map<String, String> extraDims(Map<String, Object> slots) {
        Map<String, String> out = new LinkedHashMap<>();
        if (!(slots.get(K_DIMS) instanceof Map<?, ?> map)) {
            return out;
        }
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = e.getKey() == null ? null : String.valueOf(e.getKey());
            if (validDimKey(key) && e.getValue() != null && out.size() < DIMS_MAX) {
                out.put(key, cut(String.valueOf(e.getValue()).trim(), DIM_VALUE_MAX));
            }
        }
        return out;
    }

    /** 反序列化清洗：脏键/脏值丢弃，不做猜测性保留 */
    private static Map<String, String> sanitizeDims(Object raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (!(raw instanceof Map<?, ?> map)) {
            return out;
        }
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = e.getKey() == null ? null : String.valueOf(e.getKey());
            if (!validDimKey(key) || e.getValue() == null) {
                continue;
            }
            String value = String.valueOf(e.getValue()).trim();
            if (!value.isEmpty() && out.size() < DIMS_MAX) {
                out.put(key, cut(value, DIM_VALUE_MAX));
            }
        }
        return out;
    }

    private static boolean validDimKey(String key) {
        return key != null && key.matches("[a-zA-Z][a-zA-Z0-9_]{0,31}");
    }

    private static void putIfPresent(Map<String, String> dims, String key, String value) {
        if (value != null && !value.isBlank()) {
            dims.put(key, value.trim());
        }
    }

    /**
     * 已过科目不生成任务：从科目列表剔除"已过科目"文本中命中的项（包含关系，兼容
     * "科目一 综合素质" 与 "综合素质" 两种写法）。全部命中时返回空列表——空科目计划
     * 不允许生成，由调用方拦截并引导重选（ChatConfirmOps 提交时 / PlanChatGenerateService 落库前）。
     */
    public static List<String> subjectsExcludingPassed(List<String> subjects, String passedText) {
        if (subjects == null || subjects.isEmpty() || passedText == null || passedText.isBlank()) {
            return subjects == null ? List.of() : subjects;
        }
        List<String> passed = new ArrayList<>();
        for (String token : passedText.split("[,，、;；/|\\n]+")) {
            String s = token.trim();
            if (!s.isEmpty()) {
                passed.add(s);
            }
        }
        if (passed.isEmpty()) {
            return subjects;
        }
        List<String> kept = subjects.stream()
                .filter(subject -> passed.stream().noneMatch(p -> hits(p, subject)))
                .toList();
        return kept;
    }

    private static boolean hits(String passed, String subject) {
        String p = passed.replaceAll("\\s+", "");
        String s = subject.replaceAll("\\s+", "");
        return p.contains(s) || s.contains(p);
    }

    public static ChatPendingConfirm pending(Map<String, Object> slots) {
        return toPending(slots.get(K_PENDING));
    }

    public static boolean returnSummary(Map<String, Object> slots) {
        return Boolean.TRUE.equals(slots.get(K_RETURN_SUMMARY));
    }

    /* ------------------------------ 写入 ------------------------------ */

    public static void putGoalType(Map<String, Object> slots, String code, String label) {
        GoalType type = GoalType.parse(code);
        slots.put(GOAL_TYPE, type.code());
        slots.put(GOAL_TYPE_LABEL, cut(label == null || label.isBlank() ? type.label() : label, 20));
    }

    public static void putTitle(Map<String, Object> slots, String title) {
        if (title != null && !title.isBlank()) {
            slots.put(TITLE, cut(title.trim(), TITLE_MAX));
        }
    }

    public static void putGoalDetail(Map<String, Object> slots, String detail) {
        if (detail != null && !detail.isBlank()) {
            slots.put(GOAL_DETAIL, cut(detail.trim(), DETAIL_MAX));
        }
    }

    /** 返回是否写入成功（至少 1 项有效） */
    public static boolean putSubjects(Map<String, Object> slots, List<String> subjects) {
        List<String> list = normalizeSubjects(subjects);
        if (list.isEmpty()) {
            return false;
        }
        slots.put(SUBJECTS, list);
        return true;
    }

    public static void clearSubjects(Map<String, Object> slots) {
        slots.remove(SUBJECTS);
    }

    public static void putDeadline(Map<String, Object> slots, LocalDate date) {
        slots.put(DEADLINE, date.toString());
    }

    public static void putWeeklyHours(Map<String, Object> slots, BigDecimal hours) {
        slots.put(WEEKLY_HOURS, hours.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
    }

    public static void putBaseLevel(Map<String, Object> slots, String level) {
        slots.put(BASE_LEVEL, level);
        slots.remove(BASE_LEVEL_SKIPPED);
    }

    public static void putBaseLevelSkipped(Map<String, Object> slots, boolean skipped) {
        if (skipped) {
            slots.remove(BASE_LEVEL);
            slots.put(BASE_LEVEL_SKIPPED, true);
        } else {
            slots.remove(BASE_LEVEL_SKIPPED);
        }
    }

    public static void putMaterial(Map<String, Object> slots, String text) {
        slots.put(MATERIAL, text == null ? "" : cut(text.trim(), MATERIAL_MAX));
    }

    // ===== v2 EXAM 专属维度写入（空白即清除，避免残留旧值） =====
    public static void putStage(Map<String, Object> slots, String value) {
        putOrClear(slots, STAGE, value, STAGE_MAX);
    }

    public static void putExamScope(Map<String, Object> slots, String value) {
        putOrClear(slots, EXAM_SCOPE, value, EXAM_SCOPE_MAX);
    }

    public static void putPassedSubjects(Map<String, Object> slots, String value) {
        putOrClear(slots, PASSED_SUBJECTS, value, PASSED_SUBJECTS_MAX);
    }

    public static void putIntensity(Map<String, Object> slots, String value) {
        putOrClear(slots, INTENSITY, value, INTENSITY_MAX);
    }

    public static void putModuleDiagnosis(Map<String, Object> slots, String value) {
        putOrClear(slots, MODULE_DIAGNOSIS, value, MODULE_DIAGNOSIS_MAX);
    }

    public static String practiceFrequency(Map<String, Object> slots) {
        return str(slots, PRACTICE_FREQUENCY);
    }

    public static void putPracticeFrequency(Map<String, Object> slots, String value) {
        putOrClear(slots, PRACTICE_FREQUENCY, value, PRACTICE_FREQUENCY_MAX);
    }

    private static void putOrClear(Map<String, Object> slots, String key, String value, int max) {
        if (value == null || value.isBlank()) {
            slots.remove(key);
        } else {
            slots.put(key, cut(value.trim(), max));
        }
    }

    public static void setPending(Map<String, Object> slots, ChatPendingConfirm pending) {
        if (pending == null) {
            slots.remove(K_PENDING);
        } else {
            slots.put(K_PENDING, pendingToMap(pending));
        }
    }

    public static void clearPending(Map<String, Object> slots) {
        slots.remove(K_PENDING);
    }

    public static void setReturnSummary(Map<String, Object> slots, boolean value) {
        if (value) {
            slots.put(K_RETURN_SUMMARY, true);
        } else {
            slots.remove(K_RETURN_SUMMARY);
        }
    }

    public static void setGoalSuggest(Map<String, Object> slots, List<Map<String, Object>> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            slots.remove(K_GOAL_SUGGEST);
            return;
        }
        slots.put(K_GOAL_SUGGEST, candidates);
    }

    public static void clearGoalSuggest(Map<String, Object> slots) {
        slots.remove(K_GOAL_SUGGEST);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> goalSuggest(Map<String, Object> slots) {
        Object raw = slots.get(K_GOAL_SUGGEST);
        return raw instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    public static void putExamView(Map<String, Object> slots, Map<String, Object> payload) {
        slots.put(K_EXAM_VIEW, payload);
    }

    public static void clearExamView(Map<String, Object> slots) {
        slots.remove(K_EXAM_VIEW);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> examView(Map<String, Object> slots) {
        Object raw = slots.get(K_EXAM_VIEW);
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    /* ------------------------------ 统一必填校验 ------------------------------ */

    /** 缺失字段清单（顺序固定）；空列表 = 可生成 */
    public static List<String> validateRequiredSlots(Map<String, Object> slots) {
        return validateRequiredSlots(slots, null);
    }

    /** 新增重载：带上 exam_profile_json 做投影一致性校验 */
    public static List<String> validateRequiredSlots(Map<String, Object> slots, String examProfileJson) {
        List<String> missing = new ArrayList<>();
        for (String key : REQUIRED) {
            if (BASE_LEVEL.equals(key) && Boolean.TRUE.equals(slots.get(BASE_LEVEL_SKIPPED))) {
                continue;
            }
            if (!hasSlot(slots, key)) {
                missing.add(key);
            }
        }
        if (projectionMismatch(slots, examProfileJson)) {
            missing.add(EXAM_PROJECTION);
        }
        return missing;
    }

    /** 已确认科目与投影不一致 → 拦截 */
    private static boolean projectionMismatch(Map<String, Object> slots, String examProfileJson) {
        List<String> accepted = acceptedNames(examProfileJson);
        if (accepted.isEmpty()) {
            return false;   // 还没确认过科目：不校验（旧会话/未进 EXAM_PROFILE 的会话不受影响）
        }
        return !accepted.equals(subjects(slots));
    }

    private static List<String> acceptedNames(String examProfileJson) {
        if (examProfileJson == null || examProfileJson.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(examProfileJson);
            JsonNode subjects = root.path("subjects");
            List<String> names = new ArrayList<>();
            if (subjects.isArray()) {
                for (JsonNode item : subjects) {
                    if (item.path("accepted").asBoolean(false)) {
                        String name = item.path("name").asText("");
                        if (!name.isBlank()) {
                            names.add(name);
                        }
                    }
                }
            }
            return names;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static List<Map<String, Object>> sanitizeGoalSuggest(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            GoalType type = GoalType.parseOrNull(map.get("goalType") == null
                    ? null : String.valueOf(map.get("goalType")));
            if (type == null || !type.isNewChoice()) {
                continue;
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("goalType", type.code());
            Object labelRaw = map.get("label");
            String labelVal = labelRaw == null ? type.label() : String.valueOf(labelRaw);
            one.put("label", cut(labelVal, 20));
            double confidence = map.get("confidence") instanceof Number n ? n.doubleValue() : 0;
            one.put("confidence", Math.max(0, Math.min(1, confidence)));
            Object reasonRaw = map.get("reason");
            String reasonVal = reasonRaw == null ? "" : String.valueOf(reasonRaw);
            one.put("reason", cut(reasonVal, 80));
            out.add(one);
            if (out.size() >= 3) {
                break;
            }
        }
        return out;
    }

    public static boolean hasSlot(Map<String, Object> slots, String key) {
        Object v = slots.get(key);
        if (v == null) {
            return false;
        }
        if (SUBJECTS.equals(key)) {
            return v instanceof List<?> l && !l.isEmpty();
        }
        if (WEEKLY_HOURS.equals(key)) {
            BigDecimal h = toDecimal(v);
            return h != null && h.compareTo(BigDecimal.ZERO) > 0;
        }
        return !String.valueOf(v).isBlank();
    }

    public static String missingText(List<String> missing) {
        if (missing == null || missing.isEmpty()) {
            return "";
        }
        return missing.stream().map(k -> FIELD_NAMES.getOrDefault(k, k)).reduce((a, b) -> a + "、" + b).orElse("");
    }

    /* ------------------------------ 数值换算 ------------------------------ */

    /**
     * 每周小时数：DAY → ×7，WEEK → 原值；取 0.5 粒度。
     * 只做单位换算与取整，不做 clamp（超范围由调用方提示重填，绝不静默改用户意图）。
     */
    public static BigDecimal toWeekly(BigDecimal amount, String unit) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal weekly = "DAY".equalsIgnoreCase(unit) ? amount.multiply(BigDecimal.valueOf(7)) : amount;
        return weekly.setScale(1, RoundingMode.HALF_UP);
    }

    public static boolean validHours(BigDecimal hours) {
        return hours != null
                && hours.compareTo(HOURS_MIN) >= 0
                && hours.compareTo(HOURS_MAX) <= 0;
    }

    public static String hoursText(BigDecimal hours) {
        return hours == null ? "" : hours.stripTrailingZeros().toPlainString();
    }

    /* ------------------------------ 枚举文案 ------------------------------ */

    public static Map<String, String> baseLevelLabels() {
        return Map.of(
                "ZERO", "零基础",
                "BASIC", "入门基础",
                "INTERMEDIATE", "中等水平",
                "ADVANCED", "扎实进阶");
    }

    public static String baseLevelLabel(String level) {
        return baseLevelLabels().getOrDefault(level == null ? "" : level, "");
    }

    /* ------------------------------ 内部工具 ------------------------------ */

    @SuppressWarnings("unchecked")
    private static List<String> normalizeSubjects(List<?> raw) {
        if (raw == null) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (Object o : raw) {
            if (o == null) {
                continue;
            }
            String s = String.valueOf(o).trim();
            if (s.isEmpty()) {
                continue;
            }
            set.add(cut(s, SUBJECT_MAX));
            if (set.size() >= SUBJECT_COUNT_MAX) {
                break;
            }
        }
        return new ArrayList<>(set);
    }

    private static void putTrimmed(Map<String, Object> slots, String key, Object v, int max) {
        String s = String.valueOf(v).trim();
        if (!s.isEmpty()) {
            slots.put(key, cut(s, max));
        }
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static LocalDate parseIso(String value) {
        if (value == null) {
            return null;
        }
        String s = value.trim();
        if (s.length() > 10) {
            s = s.substring(0, 10);
        }
        try {
            return LocalDate.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static BigDecimal toDecimal(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof BigDecimal b) {
            return b;
        }
        if (v instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static ChatPendingConfirm toPending(Object v) {
        if (!(v instanceof Map<?, ?> m)) {
            return null;
        }
        Map<String, Object> map = (Map<String, Object>) m;
        Object value = map.get("value");
        if (value == null) {
            return null;
        }
        return new ChatPendingConfirm(
                String.valueOf(map.getOrDefault("kind", ChatPendingConfirm.KIND_DEADLINE)),
                String.valueOf(value),
                String.valueOf(map.getOrDefault("display", value)));
    }

    private static Map<String, Object> pendingToMap(ChatPendingConfirm p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", p.getKind());
        m.put("value", p.getValue());
        m.put("display", p.getDisplay());
        return m;
    }
}
