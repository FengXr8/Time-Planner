package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读 exam_type_config：字段定义 + 常见科目提示。
 * 红线：subject_suggestion 只是"演示用提示"，不是核实过的考试信息。
 */
@Service
public class ExamTypeService {

    public record ExamTypeConfig(String targetType,
                                 String examCode,
                                 String displayName,
                                 List<String> requiredFields,
                                 List<String> optionalFields,
                                 List<String> subjectSuggestion,
                                 String promptTemplateCode) {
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
            return "CERT_TEACHER";
        }
        return null;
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
                str(row.get("prompt_template_code")));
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
}
