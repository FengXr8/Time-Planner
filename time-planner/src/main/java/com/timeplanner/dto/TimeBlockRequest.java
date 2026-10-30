package com.timeplanner.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 时间块新增/修改请求
 * 时间格式：yyyy-MM-dd HH:mm
 */
@Data
public class TimeBlockRequest {

    @NotNull(message = "请选择分类")
    private Long categoryId;

    @NotNull(message = "请选择开始时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime startTime;

    @NotNull(message = "请选择结束时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime endTime;

    private String note;

    /** 打卡补记来源的每日任务 ID；为 null 表示普通手工记录 */
    private Long taskId;
}
