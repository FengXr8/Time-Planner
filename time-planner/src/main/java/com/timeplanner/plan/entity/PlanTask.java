package com.timeplanner.plan.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 计划任务（对应表 plan_task，意图层产物 + 下发状态回流）
 * status：PENDING/DISPENSED/DONE/DELAYED/CUT/ARCHIVED
 */
@Data
@TableName("plan_task")
public class PlanTask {

    public static final int PRIORITY_CORE = 1;
    public static final int PRIORITY_IMPORTANT = 2;
    public static final int PRIORITY_OPTIONAL = 3;

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_DISPENSED = "DISPENSED";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_DELAYED = "DELAYED";
    public static final String STATUS_CUT = "CUT";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    private Long phaseId;

    /** 版本号（重排留档） */
    private Integer version;

    private String subject;

    /** 任务标题（具体到科目与内容单元） */
    private String title;

    /** 完成标准：做完哪些题/产出什么笔记/通过什么自测（可空） */
    private String completionCriteria;

    /** 预估时长（分钟） */
    private Integer estMinutes;

    /** 1-核心 2-重要 3-可选 */
    private Integer priority;

    /** 任务类型（INPUT/PRACTICE/RECITE/OUTPUT；RULE 兜底与手工计划为 NULL，不参与 L2 校验） */
    private String taskType;

    /** 已下发到的日期（NULL=未下发） */
    private LocalDate dispensedDate;

    private String status;

    /** 手动清单计划的打卡时刻（可补记；AI 计划为 NULL） */
    private LocalDateTime completedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
