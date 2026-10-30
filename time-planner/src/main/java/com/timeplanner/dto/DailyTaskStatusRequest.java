package com.timeplanner.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 每日任务状态变更请求（打卡 / 撤销 / 跳过）
 */
@Data
public class DailyTaskStatusRequest {

    @NotBlank(message = "请选择目标状态")
    private String status;
}
