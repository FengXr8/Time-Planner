package com.timeplanner.plan.chat.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * exam_profile_json 的强类型视图。
 * 权威源：subjects[]；slots.subjects 只是供旧生成器消费的投影。
 */
@Data
public class ExamProfile {

    private int schema = 1;
    private String goalType;
    private Map<String, String> fields = new LinkedHashMap<>();
    private List<ExamSubject> subjects = new ArrayList<>();
    private String sourceSummary = "用户手动填写";

    public static ExamProfile empty(String goalType) {
        ExamProfile profile = new ExamProfile();
        profile.setGoalType(goalType);
        return profile;
    }

    public boolean hasSubjects() {
        return subjects != null && !subjects.isEmpty();
    }

    /** 已确认科目名（有序）——投影一致性校验与 slots.subjects 的唯一比对源 */
    public List<String> acceptedNames() {
        List<String> names = new ArrayList<>();
        if (subjects == null) {
            return names;
        }
        for (ExamSubject subject : subjects) {
            if (subject != null && Boolean.TRUE.equals(subject.getAccepted())
                    && subject.getName() != null && !subject.getName().isBlank()) {
                names.add(subject.getName());
            }
        }
        return names;
    }
}
