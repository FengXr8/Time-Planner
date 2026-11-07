package com.timeplanner.plan.chat.dto;

import lombok.Data;

import java.util.Map;

/**
 * 历史消息（只追加不改写）
 * meta.display 用于「当时选了什么」的只读回显，前端不重放可交互控件。
 */
@Data
public class ChatMessageVO {

    private Long id;
    private String role;
    private String content;
    private String stage;
    private Map<String, Object> meta;
    private String createdAt;
}
