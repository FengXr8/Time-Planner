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

    /** 顺延任务到指定日期（MANUAL/PLAN 均可；PLAN 同步 plan_task.dispensedDate） */
    @PostMapping("/{id}/defer")
    @RequirePermission("task:edit")
    public Result<DailyTaskVO> defer(@RequestAttribute("currentUserId") Long userId,
                                     @PathVariable Long id,
                                     @Valid @RequestBody DeferRequest req) {
        return Result.ok(dailyTaskService.defer(userId, id, req.targetDate()));
    }

    /** 拆分任务（仅 MANUAL；PLAN 返回 1008） */
    @PostMapping("/{id}/split")
    @RequirePermission("task:edit")
    public Result<List<DailyTaskVO>> split(@RequestAttribute("currentUserId") Long userId,
                                           @PathVariable Long id,
                                           @Valid @RequestBody SplitRequest req) {
        return Result.ok(dailyTaskService.split(userId, id, req.splitMinutes()));
    }

    /** 缩短任务预估时长（MANUAL/PLAN 均可；PLAN 同步 plan_task.estMinutes） */
    @PutMapping("/{id}/shorten")
    @RequirePermission("task:edit")
    public Result<DailyTaskVO> shorten(@RequestAttribute("currentUserId") Long userId,
                                       @PathVariable Long id,
                                       @Valid @RequestBody ShortenRequest req) {
        return Result.ok(dailyTaskService.shorten(userId, id, req.newMinutes()));
    }

    public record DeferRequest(
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd")
            @jakarta.validation.constraints.NotNull(message = "目标日期不能为空") LocalDate targetDate) {
    }

    public record SplitRequest(
            @jakarta.validation.constraints.NotEmpty(message = "分段时长不能为空")
            @jakarta.validation.constraints.Size(min = 2, message = "至少拆成 2 段")
            List<@jakarta.validation.constraints.Min(10) Integer> splitMinutes) {
    }

    public record ShortenRequest(
            @jakarta.validation.constraints.NotNull(message = "新时长不能为空")
            @jakarta.validation.constraints.Min(value = 10, message = "时长至少 10 分钟")
            Integer newMinutes) {
    }
}
