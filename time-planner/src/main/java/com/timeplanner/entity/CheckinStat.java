package com.timeplanner.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 每日打卡统计快照（对应表 checkin_stat）
 * streak 存“当日结算值”：当日成功则累加，失败归零；
 * 展示用的“当前连续天数”由接口按口径计算（今天未完成时取上一有效日）。
 */
@Data
@TableName("checkin_stat")
public class CheckinStat {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private LocalDate statDate;

    private Integer totalCount;

    private Integer doneCount;

    private Integer skippedCount;

    /** 百分比 0-100 */
    private BigDecimal completionRate;

    /** 1-达标 0-未达标 */
    private Integer success;

    /** 截至当日结算的连续成功天数 */
    private Integer streak;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
