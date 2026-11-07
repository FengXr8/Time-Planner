package com.timeplanner.controller;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.dto.*;
import com.timeplanner.service.StatsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * 模块 F 统计分析接口（投入口径）
 * 权限：stats:view
 */
@RestController
@RequestMapping("/api/stats")
@RequirePermission("stats:view")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/overview")
    public Result<StatsOverviewVO> overview(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        return Result.ok(statsService.overview(userId, start, end));
    }

    @GetMapping("/category")
    public Result<List<StatsCategoryVO>> category(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        return Result.ok(statsService.category(userId, start, end));
    }

    @GetMapping("/daily")
    public Result<List<StatsDailyTrendVO>> daily(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        return Result.ok(statsService.daily(userId, start, end));
    }

    @GetMapping("/completion")
    public Result<List<StatsCompletionVO>> completion(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        return Result.ok(statsService.completion(userId, start, end));
    }

    @GetMapping("/plan-actual")
    public Result<List<StatsPlanActualVO>> planActual(@RequestAttribute("currentUserId") Long userId) {
        return Result.ok(statsService.planActual(userId));
    }

    @GetMapping(value = "/export.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportCsv(
            @RequestAttribute("currentUserId") Long userId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        byte[] csv = statsService.exportCsv(userId, start, end);
        String filename = URLEncoder.encode("stats_" + LocalDate.now() + ".csv", StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv);
    }
}
