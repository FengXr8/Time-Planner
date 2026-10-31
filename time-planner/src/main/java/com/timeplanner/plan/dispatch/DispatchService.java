package com.timeplanner.plan.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.plan.dispatch.dto.DelayedTaskVO;
import com.timeplanner.plan.dispatch.dto.DispatchResultVO;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanTreeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 计划确认下发（模块 E）
 *
 * 同步执行、单事务、对 study_plan 行加悲观锁；
 * 幂等三层：状态校验静默返回 + daily_task 唯一键 upsert + 事务回滚不留半成品。
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private final StudyPlanMapper studyPlanMapper;
    private final PlanTaskMapper planTaskMapper;
    private final PlanTreeService treeService;
    private final DailyTaskUpsertMapper dailyTaskUpsertMapper;
    private final GreedyDispatcher dispatcher;
    private final ReviewGenerator reviewGenerator;
    private final List<CapacityProvider> capacityProviders;
    private final int startOffsetDays;
    private final double newTaskRatio;

    public DispatchService(StudyPlanMapper studyPlanMapper,
                           PlanTaskMapper planTaskMapper,
                           PlanTreeService treeService,
                           DailyTaskUpsertMapper dailyTaskUpsertMapper,
                           GreedyDispatcher dispatcher,
                           ReviewGenerator reviewGenerator,
                           List<CapacityProvider> capacityProviders,
                           @Value("${timeplanner.plan.dispatch.start-offset-days:1}") int startOffsetDays,
                           @Value("${timeplanner.plan.dispatch.new-task-ratio:0.8}") double newTaskRatio) {
        this.studyPlanMapper = studyPlanMapper;
        this.planTaskMapper = planTaskMapper;
        this.treeService = treeService;
        this.dailyTaskUpsertMapper = dailyTaskUpsertMapper;
        this.dispatcher = dispatcher;
        this.reviewGenerator = reviewGenerator;
        this.capacityProviders = capacityProviders;
        this.startOffsetDays = startOffsetDays;
        this.newTaskRatio = newTaskRatio;
    }

    /**
     * 确认并下发：DRAFT → CONFIRMED，任务装填到日并写入 daily_task 投影。
     * 非 DRAFT 直接返回当前统计（isNew=false），用于重复点击 / 网络重试。
     */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirmAndDispatch(StudyPlan plan) {
        StudyPlan locked = studyPlanMapper.selectByIdForUpdate(plan.getId());
        if (locked == null) {
            throw new BizException(1006, "计划不存在或无权限");
        }
        if (!StudyPlan.STATUS_DRAFT.equals(locked.getStatus())) {
            return existingResult(locked);
        }

        LocalDate today = LocalDate.now();
        if (locked.getDeadline() == null || locked.getDeadline().isBefore(today)) {
            throw new BizException(1012, "截止日期已过，请先修改截止日期");
        }

        List<GreedyDispatcher.Candidate> candidates = loadCandidates(locked);
        if (candidates.isEmpty()) {
            throw new BizException(1010, "计划没有任务，请先添加或重新生成");
        }

        Function<LocalDate, Integer> capFn = date -> resolveCap(locked, date);
        Function<LocalDate, Integer> budgetFn = date -> {
            int budget = (int) Math.floor(capFn.apply(date) * newTaskRatio);
            return Math.max(1, budget);
        };
        LocalDate from = today.plusDays(startOffsetDays);

        GreedyDispatcher.Outcome outcome =
                dispatcher.dispatch(candidates, capFn, budgetFn, from, locked.getDeadline());

        writePlacements(locked, outcome);
        List<ReviewGenerator.ReviewTask> reviews = writeReviews(locked, outcome);

        StudyPlan statusUpdate = new StudyPlan();
        statusUpdate.setId(locked.getId());
        statusUpdate.setStatus(StudyPlan.STATUS_CONFIRMED);
        studyPlanMapper.updateById(statusUpdate);

        log.info("[Dispatch] planId={} 确认下发完成：排入 {} 条（独占 {}），复习 {} 条，延期 {} 条",
                locked.getId(), outcome.placements().size(), outcome.soloCount(),
                reviews.size(), outcome.delayed().size());

        return buildResult(outcome, reviews);
    }

    /** 加载当前版本下待下发的非复习任务，并从阶段补齐 phaseSeq */
    private List<GreedyDispatcher.Candidate> loadCandidates(StudyPlan plan) {
        List<GreedyDispatcher.Candidate> candidates = new ArrayList<>();
        for (PlanTreeService.PhaseWithTasks phase : treeService.loadTree(plan.getId(), plan.getCurrentVersion())) {
            for (PlanTask task : phase.tasks()) {
                boolean pending = PlanTask.STATUS_PENDING.equals(task.getStatus());
                boolean notReview = Integer.valueOf(0).equals(task.getIsReview());
                if (pending && notReview) {
                    candidates.add(new GreedyDispatcher.Candidate(task, phase.phase().getSeq()));
                }
            }
        }
        return candidates;
    }

    /** 状态推进 + daily_task 投影写入（同一事务） */
    private void writePlacements(StudyPlan plan, GreedyDispatcher.Outcome outcome) {
        for (GreedyDispatcher.Placement placement : outcome.placements()) {
            PlanTask task = placement.task();
            task.setStatus(PlanTask.STATUS_DISPENSED);
            task.setDispensedDate(placement.date());
            planTaskMapper.updateById(task);

            DailyTask daily = new DailyTask();
            daily.setUserId(plan.getUserId());
            daily.setTaskDate(placement.date());
            daily.setTitle(task.getTitle());
            daily.setSource(DailyTask.SOURCE_PLAN);
            daily.setPlanTaskId(task.getId());
            daily.setEstMinutes(task.getEstMinutes());
            daily.setPriority(task.getPriority());
            daily.setStatus(DailyTask.STATUS_TODO);
            daily.setSortOrder(sortOrderOf(task, placement.phaseSeq()));
            dailyTaskUpsertMapper.upsertPlanTask(daily);
        }
        for (PlanTask task : outcome.delayed()) {
            PlanTask update = new PlanTask();
            update.setId(task.getId());
            update.setStatus(PlanTask.STATUS_DELAYED);
            planTaskMapper.updateById(update);
        }
    }

    /**
     * 复习任务生成并落库：plan_task 插入新行（is_review=1）+ daily_task 投影。
     * 复习与当日新知耗时叠加，超过 cap×1.2 时按配置顺延，越过截止日则丢弃该轮。
     */
    private List<ReviewGenerator.ReviewTask> writeReviews(StudyPlan plan, GreedyDispatcher.Outcome outcome) {
        Map<LocalDate, Integer> newUsed = new HashMap<>();
        for (GreedyDispatcher.Placement placement : outcome.placements()) {
            newUsed.merge(placement.date(), estOf(placement.task()), Integer::sum);
        }
        Function<LocalDate, Integer> capFn = date -> resolveCap(plan, date);
        List<ReviewGenerator.ReviewTask> reviews = reviewGenerator.generate(
                outcome.placements(), newUsed, plan.getDeadline(), capFn);

        for (ReviewGenerator.ReviewTask review : reviews) {
            PlanTask source = review.source().task();

            PlanTask task = new PlanTask();
            task.setPlanId(plan.getId());
            task.setPhaseId(source.getPhaseId());
            task.setVersion(source.getVersion());
            task.setSubject(source.getSubject());
            task.setTitle(source.getTitle() + "（第" + review.round() + "轮复习）");
            task.setEstMinutes(review.estMinutes());
            task.setPriority(PlanTask.PRIORITY_CORE);
            task.setIsReview(1);
            task.setReviewOfTaskId(source.getId());
            task.setReviewRound(review.round());
            task.setDispensedDate(review.date());
            task.setStatus(PlanTask.STATUS_DISPENSED);
            planTaskMapper.insert(task);

            DailyTask daily = new DailyTask();
            daily.setUserId(plan.getUserId());
            daily.setTaskDate(review.date());
            daily.setTitle(task.getTitle());
            daily.setSource(DailyTask.SOURCE_PLAN);
            daily.setPlanTaskId(task.getId());
            daily.setEstMinutes(review.estMinutes());
            daily.setPriority(PlanTask.PRIORITY_CORE);
            daily.setStatus(DailyTask.STATUS_TODO);
            daily.setSortOrder(sortOrderOf(task, review.source().phaseSeq()));
            dailyTaskUpsertMapper.upsertPlanTask(daily);
        }
        return reviews;
    }

    /** priority×100 + phaseSeq×10：当天核心任务在前，阶段顺序不乱 */
    private int sortOrderOf(PlanTask task, int phaseSeq) {
        int priority = task.getPriority() == null ? PlanTask.PRIORITY_IMPORTANT : task.getPriority();
        return priority * 100 + phaseSeq * 10;
    }

    private DispatchResultVO buildResult(GreedyDispatcher.Outcome outcome,
                                         List<ReviewGenerator.ReviewTask> reviews) {
        List<DelayedTaskVO> delayedTasks = outcome.delayed().stream()
                .map(t -> new DelayedTaskVO(t.getTitle(), t.getSubject(),
                        t.getEstMinutes(), t.getPriority()))
                .toList();
        List<LocalDate> dates = new ArrayList<>(outcome.placements().stream()
                .map(GreedyDispatcher.Placement::date).toList());
        reviews.forEach(r -> dates.add(r.date()));
        LocalDate first = dates.stream().min(LocalDate::compareTo).orElse(null);
        LocalDate last = dates.stream().max(LocalDate::compareTo).orElse(null);
        return new DispatchResultVO(true, outcome.placements().size(), reviews.size(),
                outcome.delayed().size(), outcome.soloCount(), outcome.capacityWarning(),
                first, last, delayedTasks);
    }

    private int estOf(PlanTask task) {
        return task.getEstMinutes() == null ? 0 : task.getEstMinutes();
    }

    /** 重复确认：从库内当前版本统计，不产生任何新行 */
    private DispatchResultVO existingResult(StudyPlan plan) {
        List<PlanTask> tasks = planTaskMapper.selectList(new QueryWrapper<PlanTask>()
                .eq("plan_id", plan.getId())
                .eq("version", plan.getCurrentVersion()));

        int dispensed = 0;
        int reviews = 0;
        int delayed = 0;
        LocalDate first = null;
        LocalDate last = null;
        List<DelayedTaskVO> delayedTasks = new ArrayList<>();

        for (PlanTask task : tasks) {
            boolean review = Integer.valueOf(1).equals(task.getIsReview());
            if (review) {
                if (isActive(task)) {
                    reviews++;
                }
                continue;
            }
            if (isActive(task)) {
                dispensed++;
                if (task.getDispensedDate() != null) {
                    first = first == null || task.getDispensedDate().isBefore(first)
                            ? task.getDispensedDate() : first;
                    last = last == null || task.getDispensedDate().isAfter(last)
                            ? task.getDispensedDate() : last;
                }
            } else if (PlanTask.STATUS_DELAYED.equals(task.getStatus())) {
                delayed++;
                delayedTasks.add(new DelayedTaskVO(task.getTitle(), task.getSubject(),
                        task.getEstMinutes(), task.getPriority()));
            }
        }
        return new DispatchResultVO(false, dispensed, reviews, delayed, 0, null,
                first, last, delayedTasks);
    }

    private boolean isActive(PlanTask task) {
        return PlanTask.STATUS_DISPENSED.equals(task.getStatus())
                || PlanTask.STATUS_DONE.equals(task.getStatus());
    }

    /** 容量兜底链：取第一个 >0 的结果，全部无法给出则 1011 */
    private int resolveCap(StudyPlan plan, LocalDate date) {
        for (CapacityProvider provider : capacityProviders) {
            int cap = provider.capOf(plan.getUserId(), plan, date);
            if (cap > 0) {
                return cap;
            }
        }
        throw new BizException(1011, "无法确定每日学习容量，请检查每周投入设置");
    }
}
