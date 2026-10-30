package com.timeplanner.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 每日任务（对应表 daily_task）
 * - source=MANUAL：用户在每日清单手工添加，可改可删
 * - source=PLAN：学习计划下发到某日的投影，仅允许状态变更（内容由计划模块维护）
 * 完成情况只写 status/completed_at，不回写计划内容
 */
@Data
@TableName("daily_task")
public class DailyTask {

    public static final String SOURCE_MANUAL = "MANUAL";
    public static final String SOURCE_PLAN = "PLAN";

    public static final String STATUS_TODO = "TODO";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_SKIPPED = "SKIPPED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 任务日期 */
    private LocalDate taskDate;

    private String title;

    /** MANUAL / PLAN */
    private String source;

    /** 关联计划任务（source=PLAN 时必填） */
    private Long planTaskId;

    private Integer estMinutes;

    /** 1-核心 2-重要 3-可选 */
    private Integer priority;

    /** TODO / DONE / SKIPPED */
    private String status;

    /** 完成时间：进入 DONE 写入，离开 DONE 清空 */
    private LocalDateTime completedAt;

    private Integer sortOrder;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
