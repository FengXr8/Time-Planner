package com.timeplanner.controller;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.dto.DailyCalendarVO;
import com.timeplanner.dto.DailyStatsVO;
import com.timeplanner.dto.DailyTaskRequest;
import com.timeplanner.dto.DailyTaskStatusRequest;
import com.timeplanner.dto.DailyTaskVO;
import com.timeplanner.service.DailyTaskService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 每日清单接口（模块 C）
 * 权限：读 task:view，写 task:edit
 */
@RestController
@RequestMapping("/api/daily-tasks")
@RequirePermission("task:view")
public class DailyTaskController {

    private final DailyTaskService dailyTaskService;

    public DailyTaskController(DailyTaskService dailyTaskService) {
        this.dailyTaskService = dailyTaskService;
    }

    /** 某日清单，date 缺省为今天 */
    @GetMapping
    @RequirePermission("task:view")
    public Result<List<DailyTaskVO>> list(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {
        return Result.ok(dailyTaskService.list(userId, date == null ? LocalDate.now() : date));
    }

    /** 当日完成率 + 当前连续天数 + 近 7 天历史 */
    @GetMapping("/stats")
    @RequirePermission("task:view")
    public Result<DailyStatsVO> stats(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {
        return Result.ok(dailyTaskService.stats(userId, date == null ? LocalDate.now() : date));
    }

    /** 打卡月历：当月任务明细（month 格式 yyyy-MM），月历网格与逐行视图共用 */
    @GetMapping("/calendar")
    @RequirePermission("task:view")
    public Result<DailyCalendarVO> calendar(@RequestAttribute("currentUserId") Long userId,
                                            @RequestParam String month) {
        return Result.ok(dailyTaskService.calendar(userId, month));
    }

    /** 新增手工任务 */
    @PostMapping
    @RequirePermission("task:edit")
    public Result<DailyTaskVO> create(@RequestAttribute("currentUserId") Long userId,
                                      @Valid @RequestBody DailyTaskRequest req) {
        return Result.ok(dailyTaskService.create(userId, req));
    }

    /** 修改内容：仅手工任务允许，计划任务返回 1008 */
    @PutMapping("/{id}")
    @RequirePermission("task:edit")
    public Result<DailyTaskVO> update(@RequestAttribute("currentUserId") Long userId,
                                      @PathVariable Long id,
                                      @Valid @RequestBody DailyTaskRequest req) {
        return Result.ok(dailyTaskService.update(userId, id, req));
    }

    /** 状态变更：打卡 / 撤销 / 跳过 */
    @PutMapping("/{id}/status")
    @RequirePermission("task:edit")
    public Result<DailyTaskVO> changeStatus(@RequestAttribute("currentUserId") Long userId,
                                            @PathVariable Long id,
                                            @Valid @RequestBody DailyTaskStatusRequest req) {
        return Result.ok(dailyTaskService.changeStatus(userId, id, req.getStatus()));
    }

    /** 删除：仅手工任务允许，计划任务返回 1008 */
    @DeleteMapping("/{id}")
    @RequirePermission("task:edit")
    public Result<Void> delete(@RequestAttribute("currentUserId") Long userId,
                               @PathVariable Long id) {
        dailyTaskService.delete(userId, id);
        return Result.ok();
    }
}
