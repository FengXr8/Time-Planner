package com.timeplanner.plan.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 一轮用户文本（clientMsgId 为会话内幂等键，前端生成 UUID）
 */
@Data
public class ChatSendRequest {

    @NotBlank(message = "内容不能为空")
    @Size(max = 5000, message = "内容过长（最多 5000 字）")
    private String content;

    @NotBlank(message = "缺少 clientMsgId")
    @Size(max = 64, message = "clientMsgId 过长")
    private String clientMsgId;
}
