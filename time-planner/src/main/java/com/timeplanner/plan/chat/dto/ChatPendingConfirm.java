package com.timeplanner.plan.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 待用户确认的解析结果（当前只有 DEADLINE 一种）
 * 持久化在会话 slots 的 _pendingConfirm 字段里：刷新页面后确认卡片仍然在，
 * 用户点「确认」才写入正式槽位（《B1 方案》§2.2）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatPendingConfirm {

    public static final String KIND_DEADLINE = "DEADLINE";

    private String kind;

    /** 机器值（ISO 日期串） */
    private String value;

    /** 展示值（2027年12月31日） */
    private String display;
}
