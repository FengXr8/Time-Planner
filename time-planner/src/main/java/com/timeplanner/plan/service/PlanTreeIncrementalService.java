package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.plan.dto.ManualTreeUpdateRequest;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.ManualPlanProjectionMapper;
import com.timeplanner.plan.mapper.PlanPhaseMapper;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 手动清单计划的增量改树（不删除未提及的行，只做"更新 / 新增 / 显式删除"）。
 *
 * 红线：
 *  1) 带 id 只更新文字列（name/goal/subject/title/estMinutes/priority/completionCriteria），
 *     绝不覆盖 status、dispensed_date、completed_at；
 *  2) 已完成（DONE）任务不可删除；阶段下存在 DONE 任务时整阶段不可删除；
 *  3) 已 DONE 任务改名/改时长后同步 daily_task 投影的 title/est_minutes；
 *  4) 删除沿用 PlanTreeService 的"先查主键再 deleteBatchIds"模式，避免空结果 gap lock 死锁。
 */
@Service
public class PlanTreeIncrementalService {

    private final PlanPhaseMapper phaseMapper;
    private final PlanTaskMapper taskMapper;
    private final ManualPlanProjectionMapper projectionMapper;

    public PlanTreeIncrementalService(PlanPhaseMapper phaseMapper,
                                      PlanTaskMapper taskMapper,
                                      ManualPlanProjectionMapper projectionMapper) {
        this.phaseMapper = phaseMapper;
        this.taskMapper = taskMapper;
        this.projectionMapper = projectionMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public void apply(StudyPlan plan, ManualTreeUpdateRequest req) {
        Long planId = plan.getId();
        Integer version = plan.getCurrentVersion();

        Set<Long> taskIdsToDelete = new LinkedHashSet<>();
        Set<Long> phaseIdsToDelete = new LinkedHashSet<>();
        collectRemovals(planId, version, req, taskIdsToDelete, phaseIdsToDelete);

        if (!taskIdsToDelete.isEmpty()) {
            taskMapper.deleteBatchIds(taskIdsToDelete);
        }
        if (!phaseIdsToDelete.isEmpty()) {
            phaseMapper.deleteBatchIds(phaseIdsToDelete);
        }

        if (req.getPhases() == null) {
            return;
        }
        int seq = 1;
        for (ManualTreeUpdateRequest.Phase p : req.getPhases()) {
            Long phaseId = upsertPhase(planId, version, seq++, p);
            if (p.getTasks() == null) {
                continue;
            }
            for (ManualTreeUpdateRequest.Task t : p.getTasks()) {
                if (t.getId() != null) {
                    updateTask(planId, version, t);
                } else {
                    insertTask(planId, version, phaseId, t);
                }
            }
        }
    }

    /** 显式删除：先校验归属与状态，全部通过后才批量删（失败整体回滚） */
    private void collectRemovals(Long planId, Integer version, ManualTreeUpdateRequest req,
                                 Set<Long> taskIdsToDelete, Set<Long> phaseIdsToDelete) {
        if (req.getRemoveTaskIds() != null) {
            for (Long taskId : req.getRemoveTaskIds()) {
                PlanTask task = loadTask(planId, version, taskId);
                if (PlanTask.STATUS_DONE.equals(task.getStatus())) {
                    throw new BizException(1013, "已完成任务不可删除");
                }
                taskIdsToDelete.add(taskId);
            }
        }
        if (req.getRemovePhaseIds() != null) {
            for (Long phaseId : req.getRemovePhaseIds()) {
                PlanPhase phase = loadPhase(planId, version, phaseId);
                List<PlanTask> under = taskMapper.selectList(new QueryWrapper<PlanTask>()
                        .eq("plan_id", planId).eq("version", version).eq("phase_id", phase.getId()));
                if (under.stream().anyMatch(t -> PlanTask.STATUS_DONE.equals(t.getStatus()))) {
                    throw new BizException(1013, "阶段下存在已完成任务，不可删除");
                }
                under.forEach(t -> taskIdsToDelete.add(t.getId()));
                phaseIdsToDelete.add(phase.getId());
            }
        }
    }

    private Long upsertPhase(Long planId, Integer version, int seq, ManualTreeUpdateRequest.Phase p) {
        if (p.getId() != null) {
            loadPhase(planId, version, p.getId());
            PlanPhase update = new PlanPhase();
            update.setId(p.getId());
            update.setSeq(seq);
            update.setName(p.getName());
            update.setGoal(p.getGoal());
            phaseMapper.updateById(update);
            return p.getId();
        }
        PlanPhase phase = new PlanPhase();
        phase.setPlanId(planId);
        phase.setVersion(version);
        phase.setSeq(seq);
        phase.setName(p.getName());
        phase.setGoal(p.getGoal());
        phaseMapper.insert(phase);
        return phase.getId();
    }

    /** 更新已存在任务：只写文字列，status / dispensed_date / completed_at 一律不碰 */
    private void updateTask(Long planId, Integer version, ManualTreeUpdateRequest.Task t) {
        PlanTask exist = loadTask(planId, version, t.getId());
        Integer estMinutes = t.getEstMinutes() != null ? t.getEstMinutes() : exist.getEstMinutes();

        PlanTask update = new PlanTask();
        update.setId(t.getId());
        update.setTitle(t.getTitle());
        update.setSubject(t.getSubject());
        update.setCompletionCriteria(t.getCompletionCriteria());
        update.setEstMinutes(estMinutes);
        update.setPriority(t.getPriority());
        taskMapper.updateById(update);

        boolean textChanged = !Objects.equals(exist.getTitle(), t.getTitle())
                || !Objects.equals(exist.getEstMinutes(), estMinutes);
        if (textChanged && PlanTask.STATUS_DONE.equals(exist.getStatus())) {
            projectionMapper.syncProjection(t.getId(), t.getTitle(), estMinutes);
        }
    }

    private void insertTask(Long planId, Integer version, Long phaseId, ManualTreeUpdateRequest.Task t) {
        PlanTask task = new PlanTask();
        task.setPlanId(planId);
        task.setPhaseId(phaseId);
        task.setVersion(version);
        task.setSubject(t.getSubject());
        task.setTitle(t.getTitle());
        task.setCompletionCriteria(t.getCompletionCriteria());
        task.setEstMinutes(t.getEstMinutes() == null ? 60 : t.getEstMinutes());
        task.setPriority(t.getPriority() == null ? PlanTask.PRIORITY_IMPORTANT : t.getPriority());
        task.setStatus(PlanTask.STATUS_PENDING);
        taskMapper.insert(task);
    }

    private PlanPhase loadPhase(Long planId, Integer version, Long phaseId) {
        PlanPhase phase = phaseMapper.selectById(phaseId);
        if (phase == null || !Objects.equals(phase.getPlanId(), planId)
                || !Objects.equals(phase.getVersion(), version)) {
            throw new BizException(1006, "阶段不存在或不属于当前计划");
        }
        return phase;
    }

    private PlanTask loadTask(Long planId, Integer version, Long taskId) {
        PlanTask task = taskMapper.selectById(taskId);
        if (task == null || !Objects.equals(task.getPlanId(), planId)
                || !Objects.equals(task.getVersion(), version)) {
            throw new BizException(1006, "任务不存在或不属于当前计划");
        }
        return task;
    }
}
