package com.timeplanner.plan.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 最近一次调度结果（学习计划页底部横幅用）
 * 优先取最近一条 replan_log；无 replan_log 时取最近确认的计划。
 * taskCount / toVersion 仅在 replan_log 命中时有值，确认计划兜底时为 null。
 */
@Data
public class RecentDispatchVO {

    private String planTitle;

    private Integer toVersion;

    private Integer taskCount;

    private LocalDateTime createdAt;
}
