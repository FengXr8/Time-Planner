package com.timeplanner.plan.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 结构化控件选项（chips / 竖排单选）
 * goalType 只在目标类型 chips 上出现，前端据此映射 EXAM/SKILL。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatOption {

    private String value;
    private String label;
    private String hint;
    private String goalType;

    public static ChatOption of(String value, String label, String hint) {
        return new ChatOption(value, label, hint, null);
    }

    public static ChatOption goal(String label, String goalType, String hint) {
        return new ChatOption(goalType, label, hint, goalType);
    }
}
