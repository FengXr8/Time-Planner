package com.timeplanner.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 时间块（对应表 time_block）
 * 跨天记录在入库时由 Service 拆分为多行，每行 block_date 不同
 */
@Data
@TableName("time_block")
public class TimeBlock {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long categoryId;

    /** 归属日期 */
    private LocalDate blockDate;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    /** 时长（分钟），落库便于统计 */
    private Integer durationMinutes;

    private String note;

    /** manual / template / plan */
    private String source;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
