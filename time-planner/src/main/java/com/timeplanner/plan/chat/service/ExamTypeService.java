package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读 exam_type_config：字段定义 + 常见科目提示 + v2 专属维度声明。
 * 红线：subject_suggestion 只是"演示用提示"，不是核实过的考试信息；
 *      v2 维度（学段/备考段/已过科目/目标强度/诊断模块）是否出现、选项取值全部由配置声明，代码零硬编码。
 */
@Service
public class ExamTypeService {

    /** v2：EXAM 专属维度声明（来自 exam_type_config.dimensions；配置为空时该问句不出现） */
    public record Dimension(String key, String label, List<String> options, boolean multi) {
    }

    public record ExamTypeConfig(String targetType,
                                 String examCode,
                                 String displayName,
                                 List<String> requiredFields,
                                 List<String> optionalFields,
                                 List<String> subjectSuggestion,
                                 String promptTemplateCode,
                                 List<Dimension> dimensions,
                                 List<String> diagnosisModules,
                                 String syllabus,
                                 int dialogueBudget) {
    }

    /** 教资学段 → 科目（R1 硬编码，R3 拆 cert_subject_map） */
    private static final Map<String, List<String>> TEACHER_STAGE_SUBJECTS = new LinkedHashMap<>();

    static {
        TEACHER_STAGE_SUBJECTS.put("幼儿园", List.of("综合素质", "保教知识与能力"));
        TEACHER_STAGE_SUBJECTS.put("小学", List.of("综合素质", "教育教学知识与能力"));
        TEACHER_STAGE_SUBJECTS.put("初中", List.of("综合素质", "教育知识与能力", "学科知识与教学能力"));
        TEACHER_STAGE_SUBJECTS.put("高中", List.of("综合素质", "教育知识与能力", "学科知识与教学能力"));
        TEACHER_STAGE_SUBJECTS.put("中职", List.of("综合素质", "教育知识与能力", "学科知识与教学能力"));
    }

    private static final Map<String, String> FIELD_LABELS;

    static {
        FIELD_LABELS = new LinkedHashMap<>();
        FIELD_LABELS.put("school", "目标院校");
        FIELD_LABELS.put("college", "学院");
        FIELD_LABELS.put("major", "专业");
        FIELD_LABELS.put("enrollYear", "报考年份");
        FIELD_LABELS.put("examDirection", "研究方向");
        FIELD_LABELS.put("examSubtype", "考试类型");
        FIELD_LABELS.put("region", "地区");
        FIELD_LABELS.put("positionDirection", "岗位方向");
        FIELD_LABELS.put("stage", "学段");
        FIELD_LABELS.put("subject", "学科");
        FIELD_LABELS.put("examCode", "证书类型");
    }

    private final ExamTypeConfigMapper mapper;
    private final ObjectMapper json;

    public ExamTypeService(ExamTypeConfigMapper mapper, ObjectMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    public static String fieldLabel(String key) {
        return FIELD_LABELS.getOrDefault(key, key);
    }

    public ExamTypeConfig get(String examCode) {
        if (examCode == null || examCode.isBlank()) {
            return null;
        }
        for (Map<String, Object> row : mapper.selectActive()) {
            if (examCode.equalsIgnoreCase(str(row.get("exam_code")))) {
                return toConfig(row);
            }
        }
        return null;
    }

    public ExamTypeConfig defaultFor(String goalType) {
        return switch (goalType == null ? "" : goalType) {
            case "POSTGRAD" -> get("POSTGRAD_DEFAULT");
            case "CIVIL" -> get("CIVIL_NATIONAL");
            case "CERT" -> get("CERT_TEACHER");
            default -> null;
        };
    }

    /** 由目标详情里的关键词确定具体考试（确定性规则，不调 LLM） */
    public String resolveExamCode(String goalType, String hintText) {
        String text = hintText == null ? "" : hintText;
        if ("POSTGRAD".equals(goalType)) {
            return "POSTGRAD_DEFAULT";
        }
        if ("CIVIL".equals(goalType)) {
            if (text.contains("选调")) {
                return "CIVIL_SELECTION";
            }
            if (text.contains("省考") || text.contains("省级")) {
                return "CIVIL_PROVINCIAL";
            }
            return "CIVIL_NATIONAL";
        }
        if ("CERT".equals(goalType)) {
            if (text.contains("六级") || text.contains("CET-6") || text.contains("CET6")) {
                return "CET_6";
            }
            if (text.contains("四级") || text.contains("CET-4") || text.contains("CET4")) {
                return "CET_4";
            }
            if (text.contains("普通话")) {
                return "PSC";
            }
            if (text.contains("计算机二级") || text.contains("NCRE")) {
                return "NCRE_2";
            }
            if (text.contains("软考") || text.contains("软件测评")) {
                return "SOFT_TESTER";
            }
            if (text.contains("法考") || text.contains("法律职业")) {
                return "LEGAL_EXAM";
            }
            // v2 白名单：仅命中教资关键词才落到 CERT_TEACHER；其余证书（CPA/CFA/建造师等）返回 null → config==null → UNSUPPORTED
            if (text.contains("教资") || text.contains("教师资格") || text.contains("教师证")) {
                return "CERT_TEACHER";
            }
            return null;
        }
        return null;
    }

    /**
     * "四六级/46级"同时指向两场考试且没有单场明确字样时，判型不确定，需追问一次。
     * 确定性规则，不调 LLM：剔除"四六级"后再看是否还残留四级/六级/CET4/CET6 关键词。
     */
    public boolean cetAmbiguous(String hintText) {
        String text = hintText == null ? "" : hintText;
        if (!text.contains("四六级") && !text.contains("46级")) {
            return false;
        }
        String rest = text.replace("四六级", " ").replace("46级", " ").toUpperCase();
        return !(rest.contains("四级") || rest.contains("六级")
                || rest.contains("CET4") || rest.contains("CET-4")
                || rest.contains("CET6") || rest.contains("CET-6"));
    }

    /**
     * 解析当前考试配置：优先用档案里已确定的 examCode，否则按 goalType + hint 关键词解析。
     * 供 ChatConfirmOps / DiagnosisHandler 复用，避免判型逻辑散落。
     */
    public ExamTypeConfig resolveConfig(String goalType, String examCodeFromFields, String hint) {
        String code = (examCodeFromFields == null || examCodeFromFields.isBlank())
                ? resolveExamCode(goalType, hint) : examCodeFromFields;
        return get(code);
    }

    /** 常见科目提示（教资按学段映射；其余读配置） */
    public List<String> subjectSuggestion(ExamTypeConfig config, Map<String, String> fields) {
        if (config == null) {
            return List.of();
        }
        if ("CERT_TEACHER".equals(config.examCode())) {
            String stage = fields == null ? null : fields.get("stage");
            return TEACHER_STAGE_SUBJECTS.getOrDefault(stage == null ? "" : stage.trim(), List.of());
        }
        return config.subjectSuggestion() == null ? List.of() : config.subjectSuggestion();
    }

    public List<String> missingFields(ExamTypeConfig config, Map<String, String> fields) {
        if (config == null) {
            return List.of();
        }
        return config.requiredFields().stream()
                .filter(key -> {
                    String value = fields == null ? null : fields.get(key);
                    return value == null || value.isBlank();
                })
                .toList();
    }

    /**
     * 构造视图元数据（纯函数，不依赖 Spring）：
     * ChatViews.of(EXAM_PROFILE) 只读 slots 里的 _examView，避免静态工具类注入 Service。
     */
    public static Map<String, Object> viewPayload(ExamTypeConfig config,
                                                  Map<String, String> fields,
                                                  List<String> suggestions) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("examCode", config.examCode());
        payload.put("displayName", config.displayName());
        payload.put("notice", "资料未经官方核验，仅供参考，请以官方公告为准");
        List<Map<String, Object>> fieldViews = new java.util.ArrayList<>();
        for (String key : config.requiredFields()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key);
            item.put("label", fieldLabel(key));
            item.put("value", fields == null ? "" : fields.getOrDefault(key, ""));
            fieldViews.add(item);
        }
        payload.put("fields", fieldViews);
        payload.put("subjectSuggestion", suggestions == null ? List.of() : suggestions);
        // v2：把配置声明的专属维度与诊断模块透传给前端（配置为空时为空列表，对应问句不渲染）
        payload.put("dimensions", config.dimensions() == null ? List.of() : config.dimensions());
        payload.put("diagnosisModules", config.diagnosisModules() == null ? List.of() : config.diagnosisModules());
        return payload;
    }

    private ExamTypeConfig toConfig(Map<String, Object> row) {
        return new ExamTypeConfig(
                str(row.get("target_type")),
                str(row.get("exam_code")),
                str(row.get("display_name")),
                jsonList(row.get("required_fields")),
                jsonList(row.get("optional_fields")),
                jsonList(row.get("subject_suggestion")),
                str(row.get("prompt_template_code")),
                parseDimensions(row.get("dimensions")),
                jsonList(row.get("diagnosis_modules")),
                str(row.get("syllabus")),
                toInt(row.get("dialogue_budget")));
    }

    /**
     * 配置声明的节级大纲 → MATERIAL 默认材料文本（用户跳过粘贴时使用）。
     * 只渲染与待考科目匹配的科目；placeholder=true 的科目输出 hint（仅框架，提示走 MATERIAL）。
     * 无配置或解析失败返回空串（调用方保持原流程）。
     */
    public String defaultSyllabusText(ExamTypeConfig config, List<String> subjects) {
        if (config == null || config.syllabus() == null || config.syllabus().isBlank()) {
            return "";
        }
        try {
            JsonNode root = json.readTree(config.syllabus());
            StringBuilder sb = new StringBuilder();
            var it = root.fields();
            while (it.hasNext()) {
                var entry = it.next();
                String subjectName = entry.getKey();
                JsonNode node = entry.getValue();
                // 顶层 "_" 前缀键为考试通用说明（分制/及格线/备考方法论），不按科目过滤，恒定渲染
                boolean meta = subjectName.startsWith("_");
                if (!meta && subjects != null && !subjects.isEmpty()
                        && subjects.stream().noneMatch(s -> sameSubject(s, subjectName))) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                String title = node.path("name").asText("");
                sb.append(title.isBlank() ? subjectName : title);
                if (node.path("placeholder").asBoolean(false)) {
                    sb.append("：").append(node.path("hint").asText(""));
                } else {
                    sb.append('\n');
                    for (JsonNode module : node.path("modules")) {
                        sb.append("- ").append(module.path("name").asText());
                        int weight = module.path("weight").asInt(0);
                        if (weight > 0) {
                            sb.append("（约").append(weight).append("%）");
                        }
                        List<String> chapters = new ArrayList<>();
                        for (JsonNode chapter : module.path("chapters")) {
                            chapters.add(chapter.asText());
                        }
                        if (!chapters.isEmpty()) {
                            sb.append("：").append(String.join("、", chapters));
                        }
                        sb.append('\n');
                    }
                }
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean sameSubject(String a, String b) {
        String x = a == null ? "" : a.replaceAll("\\s+", "");
        String y = b == null ? "" : b.replaceAll("\\s+", "");
        return !x.isEmpty() && !y.isEmpty() && (x.contains(y) || y.contains(x));
    }

    /** 解析 dimensions JSON：[{"key":"stage","label":"学段","options":["幼儿园","小学"],"multi":false}]；脏数据返回空 */
    private List<Dimension> parseDimensions(Object raw) {
        String text = str(raw);
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Object>> list = json.readValue(text, new TypeReference<List<Map<String, Object>>>() {
            });
            List<Dimension> out = new ArrayList<>();
            for (Map<String, Object> item : list) {
                String key = str(item.get("key"));
                if (key == null || key.isBlank()) {
                    continue;
                }
                String label = str(item.get("label"));
                List<String> options = item.get("options") instanceof List<?> l
                        ? l.stream().map(String::valueOf).toList() : List.of();
                boolean multi = Boolean.TRUE.equals(item.get("multi"))
                        || "true".equalsIgnoreCase(String.valueOf(item.getOrDefault("multi", "")));
                out.add(new Dimension(key, label == null || label.isBlank() ? key : label, options, multi));
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 当前激活配置的展示名（数据边界=支持边界），供 UNSUPPORTED 话术展示支持列表 */
    public List<String> supportedExamList() {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectActive()) {
            String name = str(row.get("display_name"));
            if (name != null && !name.isBlank() && !out.contains(name)) {
                out.add(name);
            }
        }
        return out;
    }

    private List<String> jsonList(Object raw) {
        String text = str(raw);
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(text, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String str(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof byte[] bytes) {
            return new String(bytes);
        }
        return String.valueOf(value);
    }

    /** 数值列容错：MySQL 驱动可能返回 Integer/Long/BigDecimal 或字符串；非法值按 0（未声明） */
    private static int toInt(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return value == null ? 0 : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
