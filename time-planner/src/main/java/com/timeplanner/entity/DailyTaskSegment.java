package com.timeplanner.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 每日任务分段（"主任务 + 分段子项"模型）。
 *
 * 设计约束：
 *   - 不加 @TableLogic / 无 deleted 列。
 *     调整拆分、取消拆分、删除主任务时物理删除分段行，
 *     否则软删行占用 uk_task_seq 导致重新插入报重复键。
 *   - 不映射 created_at / updated_at，由数据库默认值维护。
 */
@Data
@TableName("daily_task_segment")
public class DailyTaskSegment {

    public static final String STATUS_TODO = "TODO";
    public static final String STATUS_DONE = "DONE";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属 daily_task.id */
    private Long taskId;

    /** 段序，从 1 起 */
    private Integer seq;

    /** 本段预估时长（分钟），≥ 10 */
    private Integer estMinutes;

    /** TODO / DONE */
    private String status;

    /** 完成时间（进入 DONE 写入，离开 DONE 清空） */
    private LocalDateTime completedAt;
}
