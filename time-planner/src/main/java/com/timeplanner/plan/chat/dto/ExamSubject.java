package com.timeplanner.plan.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 考试科目候选（R1 只有 USER_MANUAL 来源，sourceStatus 恒 UNVERIFIED） */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExamSubject {

    public static final String SOURCE_UNVERIFIED = "UNVERIFIED";

    private String code;
    private String name;
    private String sourceUrl;
    private String sourceTitle;
    private String queriedAt;
    private String sourceStatus;
    private Boolean accepted;

    /** R1 手动输入科目 */
    public static ExamSubject manual(String name) {
        return new ExamSubject(null, name, null, null, null, SOURCE_UNVERIFIED, false);
    }
}
