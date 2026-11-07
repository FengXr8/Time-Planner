package com.timeplanner.plan.chat.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对话消息（对应表 plan_chat_message）
 * 只追加不改写；content 为 TEXT，服务端按阶段限长（普通 2000 / MATERIAL 5000）。
 * client_msg_id 仅在 USER 消息上非空，与 session_id 组成会话内幂等键。
 */
@Data
@TableName("plan_chat_message")
public class PlanChatMessage {

    public static final String ROLE_USER = "USER";
    public static final String ROLE_AGENT = "AGENT";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private String role;

    private String content;

    private String clientMsgId;

    private String stage;

    /** JSON：{control, display} 只读回显用 */
    private String meta;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
