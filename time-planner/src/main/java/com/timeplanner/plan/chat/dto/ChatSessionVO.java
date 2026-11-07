package com.timeplanner.plan.chat.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 会话快照（前端 useChatSession 的唯一数据源，整体替换语义）
 * planStatus 为 study_plan 的实时状态联查值 —— 生成状态权威源不在会话表（《B1 方案》§4.3）。
 */
@Data
public class ChatSessionVO {

    private Long sessionId;
    private String stage;
    private String status;
    private Map<String, Object> slots;
    private Integer msgCount;
    private Integer version;
    private Integer degraded;
    private Long planId;
    private String planStatus;
    private ChatView view;
    private ChatPendingConfirm pendingConfirm;
    private List<ChatMessageVO> messages;
}
