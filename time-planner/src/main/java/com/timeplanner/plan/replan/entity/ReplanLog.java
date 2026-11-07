package com.timeplanner.plan.replan.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 重排留档（对应表 replan_log）
 * 每次滚动重排确认后写一行；requestId 幂等，snapshotHash 记录确认依据。
 * cut_task_ids 为 JSON 列，用 JacksonTypeHandler 映射 List<Long>。
 */
@Data
@TableName(value = "replan_log", autoResultMap = true)
public class ReplanLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    /** 幂等请求ID（UUID，前端生成）；历史行允许 NULL */
    private String requestId;

    /** 确认依据快照hash（SHA-256）；历史行允许 NULL */
    private String snapshotHash;

    private Integer fromVersion;

    private Integer toVersion;

    private Integer windowDays;

    private BigDecimal completionRate;

    private Integer delayedCount;

    /** 本次提交产生的新版本任务计数，供 requestId 重试返回原始结果。 */
    private Integer resultDoneCount;

    private Integer resultDispensedCount;

    private Integer resultDelayedCount;

    private Integer actualDailyMinutes;

    /** 被裁剪任务ID数组（JSON 列） */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Long> cutTaskIds;

    private String advice;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
