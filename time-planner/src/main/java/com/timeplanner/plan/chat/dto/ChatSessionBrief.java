package com.timeplanner.plan.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 未结束会话摘要（创建会话 409 时随错误体下发，供前端弹层让用户选择"继续哪一个"）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatSessionBrief {

    private Long sessionId;
    private String title;
    private String stage;
    private String status;
}
