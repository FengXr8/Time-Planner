package com.timeplanner.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * 每日任务新增/内容修改请求
 */
@Data
public class DailyTaskRequest {

    @NotNull(message = "请选择任务日期")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate taskDate;

    @NotBlank(message = "任务标题不能为空")
    @Size(max = 200, message = "任务标题不能超过 200 字")
    private String title;

    @Min(value = 1, message = "预估时长至少 1 分钟")
    private Integer estMinutes;

    @Min(value = 1, message = "优先级取值 1-3")
    @Max(value = 3, message = "优先级取值 1-3")
    private Integer priority;

    private Integer sortOrder;
}
