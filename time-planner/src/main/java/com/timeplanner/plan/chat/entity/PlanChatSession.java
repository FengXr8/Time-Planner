package com.timeplanner.plan.chat.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 计划创建对话会话（对应表 plan_chat_session）
 *
 * status 只有 OPEN / GENERATING / CLOSED 三态；
 * degraded 是质量标记（非阶段），stage 独立记录"正在收集哪一项"。
 * 生成结果的状态权威源是 study_plan.status，本表 plan_id 只做冗余关联。
 */
@Data
@TableName("plan_chat_session")
public class PlanChatSession {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_GENERATING = "GENERATING";
    public static final String STATUS_CLOSED = "CLOSED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 流程位置，取值见 ChatStage */
    private String stage;

    /** JSON：业务槽位 + _v / _pendingConfirm / _returnSummary */
    private String slots;

    /** JSON：EXAM_PROFILE 收集结果（字段 + 科目接纳状态） */
    private String examProfileJson;

    private Long planId;

    private String status;

    /** 质量标记：连续 2 轮 LLM 降级置 1 */
    private Integer degraded;

    /** 连续降级轮数（成功抽取清零） */
    private Integer degradeStreak;

    /** 用户文本轮数（messages 成功提交 +1；confirm 不计） */
    private Integer msgCount;

    /** 乐观锁版本 */
    private Integer version;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
