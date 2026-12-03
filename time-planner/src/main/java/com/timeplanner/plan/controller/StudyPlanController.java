package com.timeplanner.plan.controller;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.plan.dto.PlanCreateRequest;
import com.timeplanner.plan.dto.PlanDetailVO;
import com.timeplanner.plan.dto.PlanParamsUpdateRequest;
import com.timeplanner.plan.dto.PlanScheduleVO;
import com.timeplanner.plan.dto.PlanTreeUpdateRequest;
import com.timeplanner.plan.dto.PlanVO;
import com.timeplanner.plan.dto.RecentDispatchVO;
import com.timeplanner.plan.dispatch.dto.DispatchPreviewVO;
import com.timeplanner.plan.dispatch.dto.DispatchResultVO;
import com.timeplanner.plan.dispatch.dto.PlanProgressVO;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO;
import com.timeplanner.plan.replan.dto.ReplanConfirmRequest;
import com.timeplanner.plan.replan.dto.ReplanResultVO;
import com.timeplanner.plan.replan.dto.ReplanVersionVO;
import com.timeplanner.plan.service.StudyPlanService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 学习计划接口（模块 D / FR-D1~D3）
 * 权限：创建 plan:create，查询 plan:view，编辑 plan:edit
 */
@RestController
@RequestMapping("/api/plans")
public class StudyPlanController {

    private final StudyPlanService studyPlanService;

    public StudyPlanController(StudyPlanService studyPlanService) {
        this.studyPlanService = studyPlanService;
    }

    /** 创建计划：落 GENERATING 并触发异步生成，前端轮询详情直至 DRAFT/FAILED */
    @PostMapping
    @RequirePermission("plan:create")
    public Result<PlanDetailVO> create(@RequestAttribute("currentUserId") Long userId,
                                       @Valid @RequestBody PlanCreateRequest req) {
        return Result.ok(studyPlanService.create(userId, req));
    }

    @GetMapping
    @RequirePermission("plan:view")
    public Result<List<PlanVO>> list(@RequestAttribute("currentUserId") Long userId) {
        return Result.ok(studyPlanService.list(userId));
    }

    /** 详情（前端 2s 轮询复用本接口） */
    @GetMapping("/{id}")
    @RequirePermission("plan:view")
    public Result<PlanDetailVO> detail(@RequestAttribute("currentUserId") Long userId,
                                       @PathVariable Long id) {
        return Result.ok(studyPlanService.detail(userId, id));
    }

    /** DRAFT 全量替换编辑 */
    @PutMapping("/{id}")
    @RequirePermission("plan:edit")
    public Result<PlanDetailVO> updateTree(@RequestAttribute("currentUserId") Long userId,
                                           @PathVariable Long id,
                                           @Valid @RequestBody PlanTreeUpdateRequest req) {
        return Result.ok(studyPlanService.updateTree(userId, id, req));
    }

    /** 确认并下发：DRAFT → CONFIRMED；重复确认幂等返回 isNew=false；startFrom 可选 TODAY/TOMORROW */
    @PostMapping("/{id}/confirm")
    @RequirePermission("plan:edit")
    public Result<DispatchResultVO> confirm(@RequestAttribute("currentUserId") Long userId,
                                            @PathVariable Long id,
                                            @RequestBody(required = false) Map<String, String> body) {
        String startFrom = body != null ? body.get("startFrom") : null;
        return Result.ok(studyPlanService.confirm(userId, id, startFrom));
    }

    /** 进度统计：模块 F 前置数据源 */
    @GetMapping("/{id}/progress")
    @RequirePermission("plan:view")
    public Result<PlanProgressVO> progress(@RequestAttribute("currentUserId") Long userId,
                                           @PathVariable Long id) {
        return Result.ok(studyPlanService.progress(userId, id));
    }

    /**
     * 最近一次调度结果（学习计划页底部横幅）：优先最近 replan_log，兜底最近确认计划，都无返回 null。
     * 一条 SQL 完成，禁止全量拉取。
     */
    @GetMapping("/recent-dispatch")
    @RequirePermission("plan:view")
    public Result<RecentDispatchVO> recentDispatch(@RequestAttribute("currentUserId") Long userId) {
        return Result.ok(studyPlanService.recentDispatch(userId));
    }

    /** 执行情况排期明细：当前版本逐日分组 + 延期/待排单列（只读） */
    @GetMapping("/{id}/schedule")
    @RequirePermission("plan:view")
    public Result<PlanScheduleVO> schedule(@RequestAttribute("currentUserId") Long userId,
                                           @PathVariable Long id) {
        return Result.ok(studyPlanService.schedule(userId, id));
    }

    /** 下发预览：只算不写，返回按周分组的日负荷与延期预判；startFrom 可选 TODAY/TOMORROW */
    @GetMapping("/{id}/dispatch-preview")
    @RequirePermission("plan:view")
    public Result<DispatchPreviewVO> dispatchPreview(
            @RequestAttribute("currentUserId") Long userId,
            @PathVariable Long id,
            @RequestParam(value = "startFrom", defaultValue = "TOMORROW") String startFrom) {
        return Result.ok(studyPlanService.preview(userId, id, startFrom));
    }

    /** 暂停：CONFIRMED → PAUSED（逻辑删除明天及以后的投影） */
    @PostMapping("/{id}/pause")
    @RequirePermission("plan:edit")
    public Result<Void> pause(@RequestAttribute("currentUserId") Long userId,
                              @PathVariable Long id) {
        studyPlanService.pause(userId, id);
        return Result.ok();
    }

    /** 恢复：PAUSED → CONFIRMED（复活投影并重新装填剩余任务） */
    @PostMapping("/{id}/resume")
    @RequirePermission("plan:edit")
    public Result<DispatchResultVO> resume(@RequestAttribute("currentUserId") Long userId,
                                           @PathVariable Long id) {
        return Result.ok(studyPlanService.resume(userId, id));
    }

    /** 参数调整：CONFIRMED / PAUSED 可改 deadline / weeklyHours，只写主表不重排 */
    @PutMapping("/{id}/params")
    @RequirePermission("plan:edit")
    public Result<PlanDetailVO> updateParams(@RequestAttribute("currentUserId") Long userId,
                                             @PathVariable Long id,
                                             @Valid @RequestBody PlanParamsUpdateRequest req) {
        return Result.ok(studyPlanService.updateParams(userId, id, req));
    }

    /** 重新排期：延期任务回待排后重排；PAUSED 调用隐含恢复；startFrom 可选 TODAY/TOMORROW */
    @PostMapping("/{id}/redispatch")
    @RequirePermission("plan:edit")
    public Result<DispatchResultVO> redispatch(@RequestAttribute("currentUserId") Long userId,
                                               @PathVariable Long id,
                                               @RequestBody(required = false) Map<String, String> body) {
        String startFrom = body != null ? body.get("startFrom") : null;
        return Result.ok(studyPlanService.redispatch(userId, id, startFrom));
    }

    /** 完成：CONFIRMED/PAUSED → COMPLETED */
    @PostMapping("/{id}/complete")
    @RequirePermission("plan:edit")
    public Result<Void> complete(@RequestAttribute("currentUserId") Long userId,
                                 @PathVariable Long id) {
        studyPlanService.complete(userId, id);
        return Result.ok();
    }

    /** 删除未下发计划：DRAFT / GENERATING / FAILED 可删，状态条件更新 + 级联清理阶段任务 */
    @DeleteMapping("/{id}")
    @RequirePermission("plan:delete")
    public Result<Void> delete(@RequestAttribute("currentUserId") Long userId,
                               @PathVariable Long id) {
        studyPlanService.delete(userId, id);
        return Result.ok();
    }

    /** 复制草稿计划：仅 DRAFT 可复制，标题追加" 副本"，走 GENERATING + 异步生成 */
    @PostMapping("/{id}/copy")
    @RequirePermission("plan:edit")
    public Result<PlanDetailVO> copy(@RequestAttribute("currentUserId") Long userId,
                                     @PathVariable Long id) {
        return Result.ok(studyPlanService.copy(userId, id));
    }

    /** 滚动重排预览（只读不落库）：统计摘要 + 候选集 + 禁独占排程 + 裁剪编排 + diff + snapshot hash */
    @PostMapping("/{id}/replan/preview")
    @RequirePermission("plan:edit")
    public Result<ReplanPreviewVO> replanPreview(@RequestAttribute("currentUserId") Long userId,
                                                 @PathVariable Long id) {
        return Result.ok(studyPlanService.replanPreview(userId, id));
    }

    /** 原子确认重排：重复 requestId 返回原版本结果；预览已变化时返回 HTTP 409。 */
    @PostMapping("/{id}/replan/confirm")
    @RequirePermission("plan:edit")
    public Result<ReplanResultVO> replanConfirm(@RequestAttribute("currentUserId") Long userId,
                                                @PathVariable Long id,
                                                @Valid @RequestBody ReplanConfirmRequest req) {
        return Result.ok(studyPlanService.replanConfirm(userId, id, req));
    }

    /** 版本时间线：plan_task 按 version 派生 + replan_log 留档 */
    @GetMapping("/{id}/versions")
    @RequirePermission("plan:view")
    public Result<List<ReplanVersionVO>> versions(@RequestAttribute("currentUserId") Long userId,
                                                  @PathVariable Long id) {
        return Result.ok(studyPlanService.versions(userId, id));
    }
}
