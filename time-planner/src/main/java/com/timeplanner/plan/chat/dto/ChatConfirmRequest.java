package com.timeplanner.plan.chat.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Map;

/**
 * 确定性控件提交（CAS：expectVersion 与 session.version 一致才落库）
 * payload 结构由 opKind 决定，见 ChatConfirmOps。
 */
@Data
public class ChatConfirmRequest {

    @NotBlank(message = "缺少 opKind")
    private String opKind;

    private Map<String, Object> payload;

    /** 前端读取到的会话版本；不一致 → 409 + 快照 */
    private Integer expectVersion;
}
