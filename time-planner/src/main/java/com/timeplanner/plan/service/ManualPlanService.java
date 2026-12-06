package com.timeplanner.plan.service;

import com.timeplanner.common.BizException;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.plan.dto.CheckinRequest;
import com.timeplanner.plan.dto.ManualPlanCreateRequest;
import com.timeplanner.plan.dto.ManualTreeUpdateRequest;
import com.timeplanner.plan.dto.PlanDetailVO;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.ManualPlanProjectionMapper;
import com.timeplanner.plan.mapper.PlanPhaseMapper;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.service.CheckinStatService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 手动清单计划（第三种计划形态）。
 *
 * 最重要的口径：
 *  1) 不预先排期下发 —— 创建与确认都不生成任何 daily_task，也不碰生成线程池 / LLM / DispatchService；
 *  2) 打卡那一刻才按需生成一条已完成的 daily_task 投影（source=MANUAL_PLAN），
 *     因为按日完成率与热力日历只认 daily_task（CheckinStatService.computeDayStat）；
 *  3) 归属日期 = 打卡时刻的日期部分（支持补记过去时间）；撤销打卡逻辑删投影并回滚重算；
 *     改补记日期 = 删旧投影 + 建新投影 + 从较早日期重算；
 *  4) 未打卡的任务不占任何一天的分母。
 */
@Service
public class ManualPlanService {

    private final StudyPlanMapper studyPlanMapper;
    private final PlanPhaseMapper planPhaseMapper;
    private final PlanTaskMapper planTaskMapper;
    private final PlanTreeIncrementalService treeIncrementalService;
    private final ManualPlanProjectionMapper projectionMapper;
    private final CheckinStatService checkinStatService;
    private final StudyPlanService studyPlanService;
    private final Clock clock;

    @Autowired
    public ManualPlanService(StudyPlanMapper studyPlanMapper,
                             PlanPhaseMapper planPhaseMapper,
                             PlanTaskMapper planTaskMapper,
                             PlanTreeIncrementalService treeIncrementalService,
                             ManualPlanProjectionMapper projectionMapper,
                             CheckinStatService checkinStatService,
                             StudyPlanService studyPlanService) {
        this(studyPlanMapper, planPhaseMapper, planTaskMapper, treeIncrementalService,
                projectionMapper, checkinStatService, studyPlanService, Clock.systemDefaultZone());
    }

    /** 测试注入固定 Clock：消除"补记时间不得晚于当前时间"与跨午夜带来的时间敏感 */
    public ManualPlanService(StudyPlanMapper studyPlanMapper,
                             PlanPhaseMapper planPhaseMapper,
                             PlanTaskMapper planTaskMapper,
                             PlanTreeIncrementalService treeIncrementalService,
                             ManualPlanProjectionMapper projectionMapper,
                             CheckinStatService checkinStatService,
                             StudyPlanService studyPlanService,
                             Clock clock) {
        this.studyPlanMapper = studyPlanMapper;
        this.planPhaseMapper = planPhaseMapper;
        this.planTaskMapper = planTaskMapper;
        this.treeIncrementalService = treeIncrementalService;
        this.projectionMapper = projectionMapper;
        this.checkinStatService = checkinStatService;
        this.studyPlanService = studyPlanService;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 创建
    /**
     * 直接落 DRAFT（create_mode=MANUAL）：不经过 GENERATING、不触发生成线程池、不调 LLM。
     * 手动场景没有 weeklyHours 输入，而 study_plan.weekly_hours 是 NOT NULL 列，故写 0 占位；
     * 该计划不走排期链路，0 不会被任何装填算法消费。
     */
    @Transactional(rollbackFor = Exception.class)
    public PlanDetailVO create(Long userId, ManualPlanCreateRequest req) {
        StudyPlan plan = new StudyPlan();
        plan.setUserId(userId);
        plan.setTitle(req.getTitle().trim());
        plan.setGoalType(req.getGoalType() == null ? StudyPlan.GOAL_TYPE_EXAM : req.getGoalType());
        plan.setCategoryId(req.getCategoryId());
        plan.setDeadline(req.getDeadline());
        plan.setWeeklyHours(BigDecimal.ZERO);
        plan.setBaseLevel(StudyPlan.BASE_BASIC);
        plan.setStatus(StudyPlan.STATUS_DRAFT);
        plan.setCreateMode(StudyPlan.CREATE_MODE_MANUAL);
        plan.setGenerator("MANUAL");
        plan.setCurrentVersion(1);
        studyPlanMapper.insert(plan);

        if (req.getPhases() != null) {
            int seq = 1;
            for (ManualPlanCreateRequest.Phase p : req.getPhases()) {
                PlanPhase phase = new PlanPhase();
                phase.setPlanId(plan.getId());
                phase.setVersion(plan.getCurrentVersion());
                phase.setSeq(seq++);
                phase.setName(p.getName());
                phase.setGoal(p.getGoal());
                planPhaseMapper.insert(phase);

                if (p.getTasks() == null) {
                    continue;
                }
                for (ManualPlanCreateRequest.Task t : p.getTasks()) {
                    PlanTask task = new PlanTask();
                    task.setPlanId(plan.getId());
                    task.setPhaseId(phase.getId());
                    task.setVersion(plan.getCurrentVersion());
                    task.setSubject(t.getSubject());
                    task.setTitle(t.getTitle());
                    task.setCompletionCriteria(t.getCompletionCriteria());
                    task.setEstMinutes(t.getEstMinutes() == null ? 60 : t.getEstMinutes());
                    task.setPriority(t.getPriority() == null ? PlanTask.PRIORITY_IMPORTANT : t.getPriority());
                    task.setStatus(PlanTask.STATUS_PENDING);
                    planTaskMapper.insert(task);
                }
            }
        }
        return studyPlanService.detail(userId, plan.getId());
    }

    // ------------------------------------------------------------------ 确认
    /**
     * 确认手动清单计划：DRAFT → CONFIRMED。
     * 绝对不调用 DispatchService / confirmAndDispatch / 任何装填逻辑（不预先下发）。
     * 重复确认幂等静默返回。
     */
    @Transactional(rollbackFor = Exception.class)
    public void confirmManual(Long userId, Long id) {
        StudyPlan plan = getOwned(userId, id);
        requireManual(plan);
        if (StudyPlan.STATUS_CONFIRMED.equals(plan.getStatus())) {
            return;
        }
        if (!StudyPlan.STATUS_DRAFT.equals(plan.getStatus())) {
            throw new BizException(1009, "仅草稿（DRAFT）状态的手动清单计划支持确认");
        }
        StudyPlan update = new StudyPlan();
        update.setId(id);
        update.setStatus(StudyPlan.STATUS_CONFIRMED);
        studyPlanMapper.updateById(update);
    }

    // ------------------------------------------------------------------ 增量改树
    /** DRAFT / CONFIRMED 可编辑；PAUSED / COMPLETED 抛 1009 */
    @Transactional(rollbackFor = Exception.class)
    public PlanDetailVO updateManualTree(Long userId, Long id, ManualTreeUpdateRequest req) {
        StudyPlan plan = getOwned(userId, id);
        requireManual(plan);
        if (!StudyPlan.STATUS_DRAFT.equals(plan.getStatus())
                && !StudyPlan.STATUS_CONFIRMED.equals(plan.getStatus())) {
            throw new BizException(1009, "已暂停或已完成的计划不支持编辑阶段任务");
        }
        treeIncrementalService.apply(plan, req);
        return studyPlanService.detail(userId, id);
    }

    // ------------------------------------------------------------------ 打卡
    /**
     * 打卡 / 撤销 / 改补记日期：
     *  - DONE：completedAt 取请求值或 now()（不得晚于 now()），写 plan_task 与 MANUAL_PLAN 的 DONE 投影，
     *    从 statDate 起重算；
     *  - PENDING：plan_task 回 PENDING + completed_at 置 NULL，逻辑删投影，从原投影日期起重算；
     *  - 改补记日期：先逻辑删旧投影再 upsert 新日期，从 min(旧, 新) 起重算（一次覆盖两边）。
     * 一个任务最多一条投影（uk_plan_task_date + ON DUPLICATE KEY 复活），重复调用幂等。
     */
    @Transactional(rollbackFor = Exception.class)
    public PlanDetailVO checkin(Long userId, Long planId, Long taskId, CheckinRequest req) {
        StudyPlan plan = getOwned(userId, planId);
        requireManual(plan);
        if (!StudyPlan.STATUS_CONFIRMED.equals(plan.getStatus())) {
            throw new BizException(1009, "仅已确认（CONFIRMED）的手动清单计划支持打卡");
        }
        PlanTask task = planTaskMapper.selectById(taskId);
        if (task == null || !Objects.equals(task.getPlanId(), planId)
                || !Objects.equals(task.getVersion(), plan.getCurrentVersion())) {
            throw new BizException(1006, "任务不存在或不属于当前计划");
        }

        DailyTask current = projectionMapper.selectActiveByPlanTaskId(taskId);
        LocalDate oldDate = current != null ? current.getTaskDate() : null;

        if (PlanTask.STATUS_DONE.equals(req.getStatus())) {
            LocalDateTime now = LocalDateTime.now(clock);
            LocalDateTime completedAt = req.getCompletedAt() != null ? req.getCompletedAt() : now;
            if (completedAt.isAfter(now)) {
                throw new BizException(1013, "补记时间不能晚于当前时间");
            }
            LocalDate statDate = completedAt.toLocalDate();

            planTaskMapper.updateManualCheckin(taskId, PlanTask.STATUS_DONE, completedAt);

            // 日期变了先移除旧投影，避免同一任务在两处各留一条已完成投影
            if (oldDate != null && !oldDate.equals(statDate)) {
                projectionMapper.logicalDeleteByPlanTaskId(taskId);
            }
            projectionMapper.upsert(userId, statDate, task.getTitle(), taskId,
                    task.getEstMinutes(), task.getPriority(), completedAt, 0);

            LocalDate recalcFrom = oldDate != null && oldDate.isBefore(statDate) ? oldDate : statDate;
            checkinStatService.recalcRange(userId, recalcFrom);
        } else {
            planTaskMapper.updateManualCheckin(taskId, PlanTask.STATUS_PENDING, null);
            projectionMapper.logicalDeleteByPlanTaskId(taskId);
            if (oldDate != null) {
                checkinStatService.recalcRange(userId, oldDate);
            }
        }
        return studyPlanService.detail(userId, planId);
    }

    // ------------------------------------------------------------------ 内部
    private void requireManual(StudyPlan plan) {
        if (!StudyPlan.CREATE_MODE_MANUAL.equals(plan.getCreateMode())) {
            throw new BizException(1009, "仅手动清单计划支持该操作");
        }
    }

    private StudyPlan getOwned(Long userId, Long id) {
        StudyPlan plan = studyPlanMapper.selectById(id);
        if (plan == null || !plan.getUserId().equals(userId)) {
            throw new BizException(1006, "计划不存在或无权限");
        }
        return plan;
    }
}
