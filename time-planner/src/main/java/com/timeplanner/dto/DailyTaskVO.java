package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 每日任务视图
 * 扩展字段（source=PLAN 时由 join 填充，MANUAL 为 null）：
 * 来源计划信息，供每日清单卡片副标题与打卡月历逐行视图使用
 */
@Data
public class DailyTaskVO {

    private Long id;
    private LocalDate taskDate;
    private String title;
    private String source;
    private Long planTaskId;
    private Integer estMinutes;
    private Integer priority;
    private String status;
    private LocalDateTime completedAt;
    private Integer sortOrder;

    /** 来源学习计划 ID（MANUAL 为 null） */
    private Long planId;
    /** 来源学习计划标题 */
    private String planTitle;
    /** 所属阶段名 */
    private String phaseName;
    /** 是否复习任务：0/1 */
    private Integer isReview;
    /** 复习轮次：1-4 */
    private Integer reviewRound;
    /** 来源计划状态（月历逐行视图行头用） */
    private String planStatus;
    /** 来源计划截止日期（月历逐行视图行头用） */
    private LocalDate planDeadline;
}
