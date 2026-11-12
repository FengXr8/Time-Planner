package com.timeplanner.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.timeplanner.admin.dto.LlmCallLogVO;
import com.timeplanner.admin.dto.PageResult;
import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.service.LlmCallLogService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * LLM 调用日志查询（模块 G 系统支撑）
 * 权限：llm:config（仅管理员）
 */
@RestController
@RequestMapping("/api/admin/llm-logs")
@RequirePermission("llm:config")
public class LlmCallLogController {

    private final LlmCallLogService logService;

    public LlmCallLogController(LlmCallLogService logService) {
        this.logService = logService;
    }

    /** 分页查询 */
    @GetMapping
    public Result<PageResult<LlmCallLogVO>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) Long planId,
            @RequestParam(required = false) Integer parseSuccess,
            @RequestParam(required = false) String finalSource) {
        Page<LlmCallLog> p = logService.page(page, size, scene, planId, parseSuccess, finalSource);
        List<LlmCallLogVO> records = p.getRecords().stream().map(this::toVO).toList();
        return Result.ok(new PageResult<>(records, p.getTotal(), p.getCurrent(), p.getSize()));
    }

    /** 详情（含 rawResponse / errorMsg） */
    @GetMapping("/{id}")
    public Result<LlmCallLogVO> detail(@PathVariable Long id) {
        LlmCallLog log = logService.getById(id);
        return Result.ok(log == null ? null : toVO(log));
    }

    private LlmCallLogVO toVO(LlmCallLog log) {
        LlmCallLogVO vo = new LlmCallLogVO();
        vo.setId(log.getId());
        vo.setUserId(log.getUserId());
        vo.setPlanId(log.getPlanId());
        vo.setTemplateId(log.getTemplateId());
        vo.setScene(log.getScene());
        vo.setExperimentTag(log.getExperimentTag());
        vo.setPromptTokens(log.getPromptTokens());
        vo.setCompletionTokens(log.getCompletionTokens());
        vo.setLatencyMs(log.getLatencyMs());
        vo.setRetryCount(log.getRetryCount());
        vo.setParseSuccess(log.getParseSuccess());
        vo.setFinalSource(log.getFinalSource());
        vo.setErrorMsg(log.getErrorMsg());
        vo.setRawResponse(log.getRawResponse());
        vo.setCreatedAt(log.getCreatedAt());
        return vo;
    }
}
