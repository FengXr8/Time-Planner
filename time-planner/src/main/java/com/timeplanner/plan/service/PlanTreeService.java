package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.mapper.PlanPhaseMapper;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 计划树持久化（阶段 + 任务）
 * 独立成组件是为了让 replaceTree 的 @Transactional 生效（避免同类自调用失效），
 * 同时供生成链路（PlanGenerateService）与人工编辑（StudyPlanService）复用
 */
@Service
public class PlanTreeService {

    private final PlanPhaseMapper phaseMapper;
    private final PlanTaskMapper taskMapper;

    public PlanTreeService(PlanPhaseMapper phaseMapper, PlanTaskMapper taskMapper) {
        this.phaseMapper = phaseMapper;
        this.taskMapper = taskMapper;
    }

    /** 加载某版本的完整树（阶段按 seq 升序，任务按 id 升序） */
    public List<PhaseWithTasks> loadTree(Long planId, Integer version) {
        List<PlanPhase> phases = phaseMapper.selectList(new QueryWrapper<PlanPhase>()
                .eq("plan_id", planId).eq("version", version).orderByAsc("seq"));
        List<PhaseWithTasks> tree = new ArrayList<>();
        for (PlanPhase p : phases) {
            List<PlanTask> tasks = taskMapper.selectList(new QueryWrapper<PlanTask>()
                    .eq("plan_id", planId).eq("version", version).eq("phase_id", p.getId()).orderByAsc("id"));
            tree.add(new PhaseWithTasks(p, tasks));
        }
        return tree;
    }

    /** 全量替换某版本的树：事务内删旧插新（供生成落库与 DRAFT 编辑共用） */
    @Transactional(rollbackFor = Exception.class)
    public void replaceTree(Long planId, Integer version, PlanSuggestion suggestion) {
        // 先查主键再按 id 批量删除，避免 DELETE WHERE plan_id=? AND version=?
        // 在空结果时仍对二级索引 idx_plan_version 加 gap lock，导致并发相邻 plan_id 死锁
        List<Long> phaseIds = phaseMapper.selectObjs(new QueryWrapper<PlanPhase>()
                        .select("id").eq("plan_id", planId).eq("version", version))
                .stream().map(o -> ((Number) o).longValue()).toList();
        if (!phaseIds.isEmpty()) {
            phaseMapper.deleteBatchIds(phaseIds);
        }
        List<Long> taskIds = taskMapper.selectObjs(new QueryWrapper<PlanTask>()
                        .select("id").eq("plan_id", planId).eq("version", version))
                .stream().map(o -> ((Number) o).longValue()).toList();
        if (!taskIds.isEmpty()) {
            taskMapper.deleteBatchIds(taskIds);
        }
        int seq = 1;
        for (PhaseSuggestion ps : suggestion.phases()) {
            PlanPhase phase = new PlanPhase();
            phase.setPlanId(planId);
            phase.setVersion(version);
            phase.setSeq(seq++);
            phase.setName(ps.name());
            phase.setGoal(ps.goal());
            phaseMapper.insert(phase);
            for (TaskSuggestion ts : ps.tasks()) {
                PlanTask task = new PlanTask();
                task.setPlanId(planId);
                task.setPhaseId(phase.getId());
                task.setVersion(version);
                task.setSubject(ts.subject());
                task.setTitle(ts.title());
                task.setCompletionCriteria(ts.completionCriteria());
                task.setEstMinutes(ts.estMinutes());
                task.setPriority(ts.priority());
                // v2：任务类型落库（结构化载体；null 表示 RULE 兜底/手工编辑未标注）
                task.setTaskType(ts.taskType() == null ? null : ts.taskType().name());
                task.setStatus(PlanTask.STATUS_PENDING);
                taskMapper.insert(task);
            }
        }
    }

    /**
     * 物理删除某计划的全部阶段与任务（跨所有 version）。
     * 复用 replaceTree 的"先查主键再按 id 批量删除"模式，避免空结果加 gap lock 引发相邻 plan_id 死锁。
     * 供未下发计划删除时级联清理使用；plan_phase / plan_task 表无 deleted 字段，只能物理删除。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteTree(Long planId) {
        List<Long> taskIds = taskMapper.selectObjs(new QueryWrapper<PlanTask>()
                        .select("id").eq("plan_id", planId))
                .stream().map(o -> ((Number) o).longValue()).toList();
        if (!taskIds.isEmpty()) {
            taskMapper.deleteBatchIds(taskIds);
        }
        List<Long> phaseIds = phaseMapper.selectObjs(new QueryWrapper<PlanPhase>()
                        .select("id").eq("plan_id", planId))
                .stream().map(o -> ((Number) o).longValue()).toList();
        if (!phaseIds.isEmpty()) {
            phaseMapper.deleteBatchIds(phaseIds);
        }
    }

    /** 阶段 + 其下任务的聚合视图 */
    public record PhaseWithTasks(PlanPhase phase, List<PlanTask> tasks) {
    }
}
