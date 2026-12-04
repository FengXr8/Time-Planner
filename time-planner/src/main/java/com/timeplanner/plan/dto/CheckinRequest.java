package com.timeplanner.plan.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDateTime;

/**
 * 手动清单计划打卡请求：
 *  - status=DONE 表示打卡（可带 completedAt 补记过去时刻，空则服务端取 now()）
 *  - status=PENDING 表示撤销打卡
 * completedAt 的日期部分决定 daily_task 投影落在哪一天。
 */
public class CheckinRequest {

    @NotBlank(message = "打卡状态不能为空")
    @Pattern(regexp = "DONE|PENDING", message = "打卡状态仅支持 DONE/PENDING")
    private String status;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime completedAt;

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
}
