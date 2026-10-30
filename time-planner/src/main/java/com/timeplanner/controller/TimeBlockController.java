package com.timeplanner.controller;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.dto.TimeBlockRequest;
import com.timeplanner.dto.TimeBlockSummaryVO;
import com.timeplanner.dto.TimeBlockVO;
import com.timeplanner.service.TimeBlockService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 时间块接口（模块 B / FR-B2 FR-B4）
 * 日期参数格式：yyyy-MM-dd；时间字段格式：yyyy-MM-dd HH:mm
 * 权限：读 timeblock:view，写 timeblock:edit
 */
@RestController
@RequestMapping("/api/time-blocks")
@RequirePermission("timeblock:view")
public class TimeBlockController {

    private final TimeBlockService timeBlockService;

    public TimeBlockController(TimeBlockService timeBlockService) {
        this.timeBlockService = timeBlockService;
    }

    /**
     * 查询：优先按 date 单日查；传 start/end 则按区间查
     */
    @GetMapping
    @RequirePermission("timeblock:view")
    public Result<List<TimeBlockVO>> list(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        if (date != null) {
            return Result.ok(timeBlockService.listByDate(userId, date));
        }
        if (start != null && end != null) {
            return Result.ok(timeBlockService.listByRange(userId, start, end));
        }
        return Result.ok(timeBlockService.listByDate(userId, LocalDate.now()));
    }

    /** 某日概览：已记录时长 / 未记录时长 / 按分类聚合 */
    @GetMapping("/summary")
    @RequirePermission("timeblock:view")
    public Result<TimeBlockSummaryVO> summary(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {
        return Result.ok(timeBlockService.summary(userId, date == null ? LocalDate.now() : date));
    }

    /** 新建：跨天自动拆分；重叠返回 1004 */
    @PostMapping
    @RequirePermission("timeblock:edit")
    public Result<List<TimeBlockVO>> create(@RequestAttribute("currentUserId") Long userId,
                                            @Valid @RequestBody TimeBlockRequest req) {
        return Result.ok(timeBlockService.create(userId, req));
    }

    /** 修改：不支持跨天；重叠返回 1004 */
    @PutMapping("/{id}")
    @RequirePermission("timeblock:edit")
    public Result<TimeBlockVO> update(@RequestAttribute("currentUserId") Long userId,
                                      @PathVariable Long id,
                                      @Valid @RequestBody TimeBlockRequest req) {
        return Result.ok(timeBlockService.update(userId, id, req));
    }

    @DeleteMapping("/{id}")
    @RequirePermission("timeblock:edit")
    public Result<Void> delete(@RequestAttribute("currentUserId") Long userId,
                               @PathVariable Long id) {
        timeBlockService.delete(userId, id);
        return Result.ok();
    }
}
