package com.timeplanner.plan.controller;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.plan.dto.CheckinRequest;
import com.timeplanner.plan.dto.ManualPlanCreateRequest;
import com.timeplanner.plan.dto.ManualTreeUpdateRequest;
import com.timeplanner.plan.dto.PlanDetailVO;
import com.timeplanner.plan.service.ManualPlanService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/**
 * 手动清单计划接口（第三种计划形态）：手填目标 + 自由增删阶段任务 + 按需打卡。
 * 与 AI 表单生成 / AI 对话生成两条链路完全隔离：本控制器不触碰 DispatchService 与生成线程池。
 * 权限复用：创建 plan:create，编辑/打卡 plan:edit。
 */
@RestController
@RequestMapping("/api/plans")
public class ManualPlanController {

    private final ManualPlanService manualPlanService;

    public ManualPlanController(ManualPlanService manualPlanService) {
        this.manualPlanService = manualPlanService;
    }

    /** 创建手动清单计划：直接落 DRAFT，不生成任何 daily_task */
    @PostMapping("/manual")
    @RequirePermission("plan:create")
    public Result<PlanDetailVO> create(@RequestAttribute("currentUserId") Long userId,
                                       @Valid @RequestBody ManualPlanCreateRequest req) {
        return Result.ok(manualPlanService.create(userId, req));
    }

    /** 确认：DRAFT → CONFIRMED，仅改状态，不预先下发（幂等） */
    @PostMapping("/{id}/confirm-manual")
    @RequirePermission("plan:edit")
    public Result<Void> confirm(@RequestAttribute("currentUserId") Long userId,
                                @PathVariable Long id) {
        manualPlanService.confirmManual(userId, id);
        return Result.ok();
    }

    /** 增量改树：DRAFT / CONFIRMED 可编辑，已完成任务与含已完成任务的阶段不可删 */
    @PutMapping("/{id}/manual-tree")
    @RequirePermission("plan:edit")
    public Result<PlanDetailVO> updateTree(@RequestAttribute("currentUserId") Long userId,
                                           @PathVariable Long id,
                                           @Valid @RequestBody ManualTreeUpdateRequest req) {
        return Result.ok(manualPlanService.updateManualTree(userId, id, req));
    }

    /** 打卡 / 撤销 / 改补记日期：打卡时按需生成 MANUAL_PLAN 的已完成 daily_task 投影 */
    @PutMapping("/{id}/tasks/{taskId}/checkin")
    @RequirePermission("plan:edit")
    public Result<PlanDetailVO> checkin(@RequestAttribute("currentUserId") Long userId,
                                        @PathVariable Long id,
                                        @PathVariable Long taskId,
                                        @Valid @RequestBody CheckinRequest req) {
        return Result.ok(manualPlanService.checkin(userId, id, taskId, req));
    }
}
