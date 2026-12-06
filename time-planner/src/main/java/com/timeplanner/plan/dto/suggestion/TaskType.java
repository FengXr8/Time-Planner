package com.timeplanner.plan.dto.suggestion;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 任务类型（模块 D v2 §6.1 第 2 条）：意图层的结构化数据载体，供 §6.2 任务类型分布校验使用。
 * <p>
 * 取值：INPUT 输入 / PRACTICE 做题 / RECITE 背诵 / OUTPUT 输出。
 * RULE 兜底与手工编辑不产出该字段（null），校验器跳过、不误报。
 * 标题前缀（如「【背诵】…」）只作前端展示装饰，不参与任何判定。
 */
public enum TaskType {

    INPUT("输入"),
    PRACTICE("做题"),
    RECITE("背诵"),
    OUTPUT("输出");

    private final String label;

    TaskType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    @JsonValue
    public String json() {
        return name();
    }

    /** 容错解析：兼容枚举名（大小写不敏感）、中文标签与常见英文别名；无法识别返回 null（视为未标注） */
    @JsonCreator
    public static TaskType from(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        for (TaskType type : values()) {
            if (type.name().equalsIgnoreCase(v) || type.label.equals(v)) {
                return type;
            }
        }
        return switch (v.toLowerCase()) {
            case "read", "learn", "study", "input" -> INPUT;
            case "practice", "exercise", "quiz", "test" -> PRACTICE;
            case "recite", "memorize", "memory" -> RECITE;
            case "output", "produce", "write" -> OUTPUT;
            default -> null;
        };
    }
}
