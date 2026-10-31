package com.timeplanner.plan.dispatch.dto;

/**
 * 延期任务摘要（下发结果 / 预览共用）
 */
public record DelayedTaskVO(String title, String subject, Integer estMinutes, Integer priority) {
}
