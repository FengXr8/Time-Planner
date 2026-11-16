package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.dto.ExamSubject;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * exam_profile_json 的读写与科目投影。
 * 唯一投影写入点：acceptAll 之后由 ChatConfirmOps 把 acceptedNames 写进 slots.subjects。
 */
@Service
public class ExamProfileService {

    private static final int SUBJECT_MAX = 50;
    private static final int SUBJECT_COUNT_MAX = 12;
    private static final int FIELD_MAX = 128;

    private final ObjectMapper json;

    public ExamProfileService(ObjectMapper json) {
        this.json = json;
    }

    public ExamProfile read(String raw, String goalType) {
        if (raw == null || raw.isBlank()) {
            return ExamProfile.empty(goalType);
        }
        try {
            ExamProfile profile = json.readValue(raw, ExamProfile.class);
            if (profile == null) {
                return ExamProfile.empty(goalType);
            }
            if (profile.getGoalType() == null) {
                profile.setGoalType(goalType);
            }
            if (profile.getFields() == null) {
                profile.setFields(new LinkedHashMap<>());
            }
            if (profile.getSubjects() == null) {
                profile.setSubjects(new ArrayList<>());
            }
            return profile;
        } catch (Exception e) {
            // 坏 JSON 不阻断会话：按空档案重新收集
            return ExamProfile.empty(goalType);
        }
    }

    public String write(ExamProfile profile) {
        try {
            profile.setSchema(1);
            return json.writeValueAsString(profile);
        } catch (Exception e) {
            throw new IllegalStateException("考试档案序列化失败", e);
        }
    }

    /** 批量写字段：空值忽略，超长截断 */
    public ExamProfile withFields(ExamProfile profile, Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return profile;
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (key.isEmpty() || value.isEmpty()) {
                continue;
            }
            profile.getFields().put(key, cut(value, FIELD_MAX));
        }
        return profile;
    }

    /** 写入科目候选（accepted=false），来源固定 USER_MANUAL */
    public ExamProfile withSubjects(ExamProfile profile, List<String> names) {
        List<String> normalized = normalize(names);
        List<ExamSubject> subjects = new ArrayList<>();
        for (String name : normalized) {
            subjects.add(ExamSubject.manual(name));
        }
        profile.setSubjects(subjects);
        profile.setSourceSummary("用户手动填写");
        return profile;
    }

    public ExamProfile acceptAll(ExamProfile profile) {
        if (profile.getSubjects() != null) {
            for (ExamSubject subject : profile.getSubjects()) {
                if (subject != null) {
                    subject.setAccepted(true);
                }
            }
        }
        return profile;
    }

    public ExamProfile clearSubjects(ExamProfile profile) {
        profile.setSubjects(new ArrayList<>());
        return profile;
    }

    /** 用户文本 → 科目名：支持换行、竖线、顿号、逗号、分号、斜杠分隔 */
    public List<String> parseSubjectNames(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String[] tokens = text.split("[\\n\\r｜|、,，;；/]+");
        List<String> raw = new ArrayList<>();
        for (String token : tokens) {
            raw.add(token);
        }
        return normalize(raw);
    }

    private List<String> normalize(List<String> names) {
        if (names == null) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String name : names) {
            String value = name == null ? "" : name.trim();
            if (value.isEmpty()) {
                continue;
            }
            set.add(cut(value, SUBJECT_MAX));
            if (set.size() >= SUBJECT_COUNT_MAX) {
                break;
            }
        }
        return new ArrayList<>(set);
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
