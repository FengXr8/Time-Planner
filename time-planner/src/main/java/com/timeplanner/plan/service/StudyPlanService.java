package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.entity.Category;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.plan.dto.*;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import com.timeplanner.plan.dispatch.DispatchService;
import com.timeplanner.plan.dispatch.dto.DispatchPreviewVO;
import com.timeplanner.plan.dispatch.dto.DispatchResultVO;
import com.timeplanner.plan.dispatch.dto.PlanProgressVO;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO;
import com.timeplanner.plan.replan.dto.ReplanConfirmRequest;
import com.timeplanner.plan.replan.dto.ReplanResultVO;
import com.timeplanner.plan.replan.dto.ReplanVersionVO;
import com.timeplanner.plan.replan.service.ReplanService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学习计划服务（模块 D 边界：到 DRAFT 为止；confirm/下发/重排归模块 E）
 * 归属红线：一切操作按 JWT 中的 userId，不信任前端传入
 */
@Service
public class StudyPlanService {

    private static final Logger log = LoggerFactory.getLogger(StudyPlanService.class);

    private final StudyPlanMapper studyPlanMapper;
    private final CategoryMapper categoryMapper;
    private final PlanGenerateService generateService;
    private final PlanTreeService treeService;
    private final DispatchService dispatchService;
    private final ReplanService replanService;
    private final boolean llmEnabled;

    public StudyPlanService(StudyPlanMapper studyPlanMapper, CategoryMapper categoryMapper,
                            PlanGenerateService generateService, PlanTreeService treeService,
                            DispatchService dispatchService, ReplanService replanService,
                            @Value("${timeplanner.plan.generator:rule}") String generator) {
        this.studyPlanMapper = studyPlanMapper;
        this.categoryMapper = categoryMapper;
        this.generateService = generateService;
        this.treeService = treeService;
        this.dispatchService = dispatchService;
        this.replanService = replanService;
        this.llmEnabled = "llm".equalsIgnoreCase(generator);
    }

    /** 创建：落 GENERATING + 触发异步生成；线程池拒绝时同步置 FAILED */
    public PlanDetailVO create(Long userId, PlanCreateRequest req) {
        if (req.getCategoryId() != null) {
            Category c = categoryMapper.selectById(req.getCategoryId());
            if (c == null || !c.getUserId().equals(userId)) {
                throw new BizException(1006, "分类不存在或无权限");
            }
        }

        StudyPlan plan = new StudyPlan();
        plan.setUserId(userId);
        plan.setTitle(req.getTitle().trim());
        plan.setGoalType(req.getGoalType());
        plan.setCategoryId(req.getCategoryId());
        plan.setDeadline(req.getDeadline());
        plan.setWeeklyHours(req.getWeeklyHours());
        plan.setBaseLevel(req.getBaseLevel());
        plan.setSubjects(req.getSubjects());
        plan.setReferenceMaterial(req.getReferenceMaterial());
        plan.setStatus(StudyPlan.STATUS_GENERATING);
        plan.setCurrentVersion(1);
        studyPlanMapper.insert(plan);

        try {
            generateService.generateAsync(plan.getId());
        } catch (TaskRejectedException e) {
            log.error("[Plan] 生成线程池已满，planId={} 置 FAILED", plan.getId());
            generateService.markFailed(plan.getId());
        }
        return detail(userId, plan.getId());
    }

    /** 我的计划列表（新建在前，过滤 FAILED 避免僵尸记录堆积） */
    public List<PlanVO> list(Long userId) {
        return studyPlanMapper.selectList(new QueryWrapper<StudyPlan>()
                        .eq("user_id", userId).ne("status", StudyPlan.STATUS_FAILED).orderByDesc("id"))
                .stream().map(p -> {
                    PlanVO vo = PlanVO.from(p);
                    vo.setLlmEnabled(llmEnabled);
                    return vo;
                }).toList();
    }

    /** 详情（轮询复用）：跨用户 404 语义 */
    public PlanDetailVO detail(Long userId, Long id) {
        StudyPlan plan = getOwned(userId, id);
        PlanDetailVO vo = new PlanDetailVO();
        PlanVO base = PlanVO.from(plan);
        // 拷贝公共字段
        vo.setId(base.getId());
        vo.setTitle(base.getTitle());
        vo.setGoalType(base.getGoalType());
        vo.setCategoryId(base.getCategoryId());
        vo.setDeadline(base.getDeadline());
        vo.setWeeklyHours(base.getWeeklyHours());
        vo.setBaseLevel(base.getBaseLevel());
        vo.setSubjects(base.getSubjects());
        vo.setStatus(base.getStatus());
        vo.setGenerator(base.getGenerator());
        vo.setCurrentVersion(base.getCurrentVersion());
        vo.setCreatedAt(base.getCreatedAt());
        vo.setReferenceMaterial(plan.getReferenceMaterial());
        vo.setLlmEnabled(llmEnabled);

        List<PlanTreeService.PhaseWithTasks> tree = treeService.loadTree(plan.getId(), plan.getCurrentVersion());
        vo.setPhases(tree.stream().map(pt -> {
            PlanDetailVO.PhaseVO pvo = new PlanDetailVO.PhaseVO();
            pvo.setId(pt.phase().getId());
            pvo.setSeq(pt.phase().getSeq());
            pvo.setName(pt.phase().getName());
            pvo.setGoal(pt.phase().getGoal());
            pvo.setTasks(pt.tasks().stream().map(t -> {
                PlanDetailVO.TaskVO tvo = new PlanDetailVO.TaskVO();
                tvo.setId(t.getId());
                tvo.setSubject(t.getSubject());
                tvo.setTitle(t.getTitle());
                tvo.setEstMinutes(t.getEstMinutes());
                tvo.setPriority(t.getPriority());
                tvo.setStatus(t.getStatus());
                return tvo;
            }).toList());
            return pvo;
        }).toList());
        return vo;
    }

    /** DRAFT 全量替换编辑：仅草稿态可编辑；防空树；事务内删旧插新 */
    public PlanDetailVO updateTree(Long userId, Long id, PlanTreeUpdateRequest req) {
        StudyPlan plan = getOwned(userId, id);
        if (!StudyPlan.STATUS_DRAFT.equals(plan.getStatus())) {
            throw new BizException(1009, "仅草稿（DRAFT）状态的计划支持编辑");
        }

        PlanSuggestion suggestion = new PlanSuggestion(plan.getTitle(), req.getPhases().stream()
                .map(p -> new PhaseSuggestion(p.getName().trim(), p.getGoal(), p.getTasks().stream()
                        .map(t -> new TaskSuggestion(t.getSubject(), t.getTitle().trim(),
                                t.getEstMinutes(), t.getPriority()))
                        .toList()))
                .toList());
        treeService.replaceTree(plan.getId(), plan.getCurrentVersion(), suggestion);
        saveMetaIfChanged(plan, req);
        return detail(userId, id);
    }

    /** 参数编辑：deadline / weeklyHours 仅在显式传入且与当前值不同时更新主表 */
    private void saveMetaIfChanged(StudyPlan plan, PlanTreeUpdateRequest req) {
        boolean metaChanged = false;
        StudyPlan meta = new StudyPlan();
        meta.setId(plan.getId());
        if (req.getDeadline() != null && !req.getDeadline().equals(plan.getDeadline())) {
            meta.setDeadline(req.getDeadline());
            metaChanged = true;
        }
        if (req.getWeeklyHours() != null
                && (plan.getWeeklyHours() == null
                || req.getWeeklyHours().compareTo(plan.getWeeklyHours()) != 0)) {
            meta.setWeeklyHours(req.getWeeklyHours());
            metaChanged = true;
        }
        if (metaChanged) {
            studyPlanMapper.updateById(meta);
        }
    }

    /**
     * 确认计划并下发（模块 E）：DRAFT → CONFIRMED + 装填到日
     * 行锁与幂等静默返回在 DispatchService 内（同一事务）。
     */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirm(Long userId, Long id) {
        return confirm(userId, id, null);
    }

    /** startFrom：TODAY / TOMORROW（null 走配置默认），用于选择下发起始日 */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirm(Long userId, Long id, String startFrom) {
        StudyPlan plan = getOwned(userId, id);
        return dispatchService.confirmAndDispatch(plan, startFrom);
    }

    /** 暂停：CONFIRMED → PAUSED，明天及以后的计划投影逻辑删除 */
    @Transactional(rollbackFor = Exception.class)
    public void pause(Long userId, Long id) {
        dispatchService.pause(getOwned(userId, id));
    }

    /** 恢复：PAUSED → CONFIRMED，复活投影并重新装填剩余任务 */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO resume(Long userId, Long id) {
        return dispatchService.resume(getOwned(userId, id));
    }

    /**
     * 已确认/已暂停计划的参数调整：只写主表，不触发重排。
     * 调整后由前端再调 redispatch 让延期任务重新装填。
     */
    @Transactional(rollbackFor = Exception.class)
    public PlanDetailVO updateParams(Long userId, Long id, PlanParamsUpdateRequest req) {
        StudyPlan plan = getOwned(userId, id);
        if (!StudyPlan.STATUS_CONFIRMED.equals(plan.getStatus())
                && !StudyPlan.STATUS_PAUSED.equals(plan.getStatus())) {
            throw new BizException(1009, "仅已确认或已暂停的计划支持调整参数");
        }
        if (req.getDeadline() == null && req.getWeeklyHours() == null) {
            throw new BizException(1013, "请至少修改截止日期或每周投入中的一项");
        }
        StudyPlan meta = new StudyPlan();
        meta.setId(plan.getId());
        if (req.getDeadline() != null) {
            meta.setDeadline(req.getDeadline());
        }
        if (req.getWeeklyHours() != null) {
            meta.setWeeklyHours(req.getWeeklyHours());
        }
        studyPlanMapper.updateById(meta);
        return detail(userId, id);
    }

    /** 重新排期：延期任务回待排后重排；PAUSED 调用隐含恢复（状态推进 CONFIRMED） */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO redispatch(Long userId, Long id, String startFrom) {
        return dispatchService.redispatch(getOwned(userId, id), startFrom);
    }

    /** 完成：CONFIRMED/PAUSED → COMPLETED */
    @Transactional(rollbackFor = Exception.class)
    public void complete(Long userId, Long id) {
        dispatchService.complete(getOwned(userId, id));
    }

    /** 进度统计（模块 F 前置） */
    public PlanProgressVO progress(Long userId, Long id) {
        return dispatchService.progress(getOwned(userId, id));
    }

    /** 下发预览（只算不写） */
    public DispatchPreviewVO preview(Long userId, Long id) {
        return dispatchService.preview(getOwned(userId, id));
    }

    /** 下发预览（指定起始日 TODAY / TOMORROW） */
    public DispatchPreviewVO preview(Long userId, Long id, String startFrom) {
        return dispatchService.preview(getOwned(userId, id), startFrom);
    }

    /** 滚动重排预览（模块 E，只读不落库）：统计摘要 + 候选集 + 禁独占排程 + 裁剪编排 + diff + hash */
    public ReplanPreviewVO replanPreview(Long userId, Long id) {
        return replanService.preview(getOwned(userId, id));
    }

    /** 原子确认重排：锁、快照 CAS、版本替换和审计日志由 ReplanService 同事务完成。 */
    public ReplanResultVO replanConfirm(Long userId, Long id, ReplanConfirmRequest req) {
        return replanService.confirm(userId, id, req);
    }

    /** 版本时间线：plan_task 按 version 派生 + replan_log 留档 */
    public List<ReplanVersionVO> versions(Long userId, Long id) {
        return replanService.versions(getOwned(userId, id));
    }

    private StudyPlan getOwned(Long userId, Long id) {
        StudyPlan plan = studyPlanMapper.selectById(id);
        if (plan == null || !plan.getUserId().equals(userId)) {
            throw new BizException(1006, "计划不存在或无权限");
        }
        return plan;
    }
}
