package com.timeplanner.plan.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.plan.dispatch.dto.DelayedTaskVO;
import com.timeplanner.plan.dispatch.dto.DispatchPreviewVO;
import com.timeplanner.plan.dispatch.dto.DispatchResultVO;
import com.timeplanner.plan.dispatch.dto.PlanProgressVO;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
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
    private final PlanStateMachine stateMachine;
    private final List<CapacityProvider> capacityProviders;
    private final int startOffsetDays;
    private final double newTaskRatio;

    public DispatchService(StudyPlanMapper studyPlanMapper,
                           PlanTaskMapper planTaskMapper,
                           PlanTreeService treeService,
                           DailyTaskUpsertMapper dailyTaskUpsertMapper,
                           GreedyDispatcher dispatcher,
                           PlanStateMachine stateMachine,
                           List<CapacityProvider> capacityProviders,
                           @Value("${timeplanner.plan.dispatch.start-offset-days:1}") int startOffsetDays,
                           @Value("${timeplanner.plan.dispatch.new-task-ratio:0.8}") double newTaskRatio) {
        this.studyPlanMapper = studyPlanMapper;
        this.planTaskMapper = planTaskMapper;
        this.treeService = treeService;
        this.dailyTaskUpsertMapper = dailyTaskUpsertMapper;
        this.dispatcher = dispatcher;
        this.stateMachine = stateMachine;
        this.capacityProviders = capacityProviders;
        this.startOffsetDays = startOffsetDays;
        this.newTaskRatio = newTaskRatio;
    }

    /**
     * 确认并下发：DRAFT → CONFIRMED，任务装填到日并写入 daily_task 投影。
     * 仅 CONFIRMED 幂等返回当前统计（isNew=false），用于重复点击 / 网络重试；
     * PAUSED 走 resume、COMPLETED 与其他状态一律 1009，避免状态机空转。
     */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirmAndDispatch(StudyPlan plan) {
        return confirmAndDispatch(plan, null);
    }

    /** startFrom：TODAY / TOMORROW（null 走配置默认 start-offset-days） */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO confirmAndDispatch(StudyPlan plan, String startFrom) {
        StudyPlan locked = lock(plan);
        if (StudyPlan.STATUS_CONFIRMED.equals(locked.getStatus())) {
            return existingResult(locked);
        }
        if (!StudyPlan.STATUS_DRAFT.equals(locked.getStatus())) {
            throw new BizException(1009, "当前状态不支持该操作");
        }
        return doDispatch(locked, false, resolveFrom(startFrom));
    }

    /**
     * 暂停：明天及以后的计划投影逻辑删除，对应任务回 PENDING；今天与过去一行不动。
     * 只回退 DISPENSED 的任务，已打卡 DONE 的不动，避免把已完成的工作重新排一遍。
     */
    @Transactional(rollbackFor = Exception.class)
    public void pause(StudyPlan plan) {
        StudyPlan locked = lock(plan);
        stateMachine.assertCanTransit(locked.getStatus(), StudyPlan.STATUS_PAUSED);
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        List<DailyTask> projections =
                dailyTaskUpsertMapper.selectPlanProjectionsFrom(locked.getId(), tomorrow);
        int deleted = 0;
        int kept = 0;
        for (DailyTask projection : projections) {
            // 已提前完成的未来任务：保留投影，否则打卡记录与统计数据会被一起删掉
            if (DailyTask.STATUS_DONE.equals(projection.getStatus())) {
                kept++;
                continue;
            }
            dailyTaskUpsertMapper.logicalDeleteById(projection.getId());
            planTaskMapper.resetToPending(projection.getPlanTaskId());
            deleted++;
        }
        advanceStatus(locked.getId(), StudyPlan.STATUS_PAUSED);
        log.info("[Dispatch] planId={} 已暂停：逻辑删除 {} 条未来投影，保留 {} 条已完成记录",
                locked.getId(), deleted, kept);
    }

    /**
     * 恢复：PAUSED → CONFIRMED。
     * 顺序为「统计已占用容量 → 重排待排任务」：
     * 已提前完成的任务仍占着日容量，重排需避开，防止同日叠车超载。
     */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO resume(StudyPlan plan) {
        StudyPlan locked = lock(plan);
        stateMachine.assertCanTransit(locked.getStatus(), StudyPlan.STATUS_CONFIRMED);
        LocalDate from = resolveFrom(null);
        Map<LocalDate, Integer> baseUsage = activeUsage(locked, from);
        return doDispatch(locked, true, from, baseUsage);
    }

    /**
     * 重新排期：DELAYED 回 PENDING 后按 resume 同款流程重排，用于「截止日/每周投入改大后仍有任务装不进」。
     * PAUSED 调用隐含恢复（状态推进 CONFIRMED），否则会与暂停「移除未来清单」的语义冲突。
     */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO redispatch(StudyPlan plan) {
        return redispatch(plan, null);
    }

    /** startFrom：TODAY / TOMORROW（null 走配置默认） */
    @Transactional(rollbackFor = Exception.class)
    public DispatchResultVO redispatch(StudyPlan plan, String startFrom) {
        StudyPlan locked = lock(plan);
        boolean paused = StudyPlan.STATUS_PAUSED.equals(locked.getStatus());
        if (!paused && !StudyPlan.STATUS_CONFIRMED.equals(locked.getStatus())) {
            throw new BizException(1009, "当前状态不支持该操作");
        }
        int reset = planTaskMapper.resetDelayedToPending(locked.getId(), locked.getCurrentVersion());
        LocalDate from = resolveFrom(startFrom);
        Map<LocalDate, Integer> baseUsage = activeUsage(locked, from);
        DispatchResultVO result = doDispatch(locked, true, from, baseUsage);
        log.info("[Dispatch] planId={} 重新排期：{} 条延期任务回待排，排入 {} 条",
                locked.getId(), reset, result.dispensedCount());
        return result;
    }

    /** 完成：CONFIRMED/PAUSED → COMPLETED，只做状态流转，不动任何投影 */
    @Transactional(rollbackFor = Exception.class)
    public void complete(StudyPlan plan) {
        StudyPlan locked = lock(plan);
        stateMachine.assertCanTransit(locked.getStatus(), StudyPlan.STATUS_COMPLETED);
        advanceStatus(locked.getId(), StudyPlan.STATUS_COMPLETED);
        log.info("[Dispatch] planId={} 已完成", locked.getId());
    }

    /**
     * 进度统计（当前版本，不含 ARCHIVED）；completionRate 为百分比 0-100。
     */
    public PlanProgressVO progress(StudyPlan plan) {
        List<PlanTask> tasks = planTaskMapper.selectList(new QueryWrapper<PlanTask>()
                .eq("plan_id", plan.getId())
                .eq("version", plan.getCurrentVersion())
                .ne("status", PlanTask.STATUS_ARCHIVED));

        int dispensed = 0;
        int done = 0;
        int delayed = 0;
        int pending = 0;
        LocalDate first = null;
        LocalDate last = null;
        for (PlanTask task : tasks) {
            if (PlanTask.STATUS_DONE.equals(task.getStatus())) {
                done++;
                dispensed++;
            } else if (PlanTask.STATUS_DISPENSED.equals(task.getStatus())) {
                dispensed++;
            } else if (PlanTask.STATUS_DELAYED.equals(task.getStatus())) {
                delayed++;
            } else if (PlanTask.STATUS_PENDING.equals(task.getStatus())) {
                pending++;
            }
            LocalDate date = task.getDispensedDate();
            if (date != null) {
                first = first == null || date.isBefore(first) ? date : first;
                last = last == null || date.isAfter(last) ? date : last;
            }
        }
        BigDecimal rate = dispensed == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(done).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(dispensed), 2, RoundingMode.HALF_UP);
        return new PlanProgressVO(tasks.size(), dispensed, done, delayed, pending, rate, first, last,
                resolveNextTaskTitle(tasks));
    }

    /**
     * 下一项未完成任务标题：
     * 取已下发（DISPENSED，状态非 DONE）且 dispensed_date 最早并 >= 今天的一条；
     * 若无未来未完成任务：存在任意已下发（含 DONE，有 dispensed_date）→「已全部完成」，
     * 无任何已下发任务 →「待下发」；计划无任务时返回 null（其余空）。
     */
    private String resolveNextTaskTitle(List<PlanTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return null;
        }
        LocalDate today = LocalDate.now();
        PlanTask next = tasks.stream()
                .filter(t -> PlanTask.STATUS_DISPENSED.equals(t.getStatus()))
                .filter(t -> t.getDispensedDate() != null && !t.getDispensedDate().isBefore(today))
                .min(Comparator.comparing(PlanTask::getDispensedDate))
                .orElse(null);
        if (next != null) {
            return next.getTitle();
        }
        if (tasks.stream().anyMatch(t -> t.getDispensedDate() != null)) {
            return "已全部完成";
        }
        return "待下发";
    }

    /** 下发预览（dry-run，不写库）：同一套装填算法，只返回日负荷与延期预判 */
    public DispatchPreviewVO preview(StudyPlan plan) {
        return preview(plan, null);
    }

    /** startFrom：TODAY / TOMORROW（null 走配置默认），决定预览首日 */
    public DispatchPreviewVO preview(StudyPlan plan, String startFrom) {
        LocalDate today = LocalDate.now();
        if (plan.getDeadline() == null || !plan.getDeadline().isAfter(today)) {
            throw new BizException(1012, "截止日期必须晚于今天，请先修改截止日期");
        }
        List<GreedyDispatcher.Candidate> candidates = loadCandidates(plan);
        if (candidates.isEmpty()) {
            throw new BizException(1010, "计划没有任务，请先添加或重新生成");
        }

        Function<LocalDate, Integer> capFn = date -> resolveCap(plan, date);
        Function<LocalDate, Integer> budgetFn = date ->
                Math.max(1, (int) Math.floor(capFn.apply(date) * newTaskRatio));
        LocalDate from = resolveFrom(startFrom);
        GreedyDispatcher.Outcome outcome =
                dispatcher.dispatch(candidates, capFn, budgetFn, from, plan.getDeadline());

        Map<LocalDate, Integer> minutes = new HashMap<>();
        Map<LocalDate, Integer> taskCounts = new HashMap<>();
        for (GreedyDispatcher.Placement placement : outcome.placements()) {
            minutes.merge(placement.date(), estOf(placement.task()), Integer::sum);
            taskCounts.merge(placement.date(), 1, Integer::sum);
        }

        List<DispatchPreviewVO.DayLoad> days = new ArrayList<>();
        List<DispatchPreviewVO.WeekLoad> weeks = new ArrayList<>();
        LocalDate cursor = from;
        LocalDate weekStart = null;
        int weekIndex = 0;
        int weekMinutes = 0;
        int weekCap = 0;
        int weekTasks = 0;
        int totalCap = 0;
        while (!cursor.isAfter(plan.getDeadline())) {
            LocalDate monday = cursor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (weekStart == null || !monday.equals(weekStart)) {
                if (weekStart != null) {
                    weeks.add(new DispatchPreviewVO.WeekLoad(weekIndex, weekStart,
                            cursor.minusDays(1), weekMinutes, weekCap, weekTasks));
                }
                weekStart = monday;
                weekIndex++;
                weekMinutes = 0;
                weekCap = 0;
                weekTasks = 0;
            }
            int cap = capFn.apply(cursor);
            int est = minutes.getOrDefault(cursor, 0);
            int tasksToday = taskCounts.getOrDefault(cursor, 0);
            double ratio = cap <= 0 ? (est > 0 ? 1.0 : 0.0) : (double) est / cap;
            days.add(new DispatchPreviewVO.DayLoad(cursor, est, cap, tasksToday,
                    Math.round(ratio * 100.0) / 100.0));
            weekMinutes += est;
            weekCap += cap;
            weekTasks += tasksToday;
            totalCap += cap;
            cursor = cursor.plusDays(1);
        }
        if (weekStart != null) {
            weeks.add(new DispatchPreviewVO.WeekLoad(weekIndex, weekStart,
                    plan.getDeadline(), weekMinutes, weekCap, weekTasks));
        }

        // 总时长按「全部候选（含延期任务）」求和：只看 placements 会把装不进的任务排除在外
        int totalEst = 0;
        for (GreedyDispatcher.Candidate candidate : candidates) {
            totalEst += estOf(candidate.task());
        }
        boolean overDeadline = totalEst > totalCap;

        String warning = outcome.capacityWarning();
        if (!outcome.delayed().isEmpty()) {
            String delayedMsg = String.format("有 %d 个任务装不进截止日期，建议延长截止日期或提高每周可投入时间。",
                    outcome.delayed().size());
            warning = warning == null ? delayedMsg : warning + delayedMsg;
        }

        int capPerDay = capFn.apply(from);
        int budgetPerDay = Math.max(1, (int) Math.floor(capPerDay * newTaskRatio));
        // 周中/周末单日容量（封顶后），取一个确定的周一/周六计算
        int weekdayCapMinutes = capFn.apply(from.with(DayOfWeek.MONDAY));
        int weekendCapMinutes = capFn.apply(from.with(DayOfWeek.SATURDAY));
        // 逐周冲突：当周总需 > 当周总容量时标记
        List<DispatchPreviewVO.WeekConflict> weekConflicts = weeks.stream()
                .map(w -> {
                    int over = Math.max(0, w.totalMinutes() - w.capMinutes());
                    return new DispatchPreviewVO.WeekConflict(
                            w.weekIndex(), w.startDate(), w.endDate(),
                            w.totalMinutes(), w.capMinutes(), over, over > 0);
                })
                .toList();
        List<DelayedTaskVO> delayedTasks = outcome.delayed().stream()
                .map(t -> new DelayedTaskVO(t.getTitle(), t.getSubject(),
                        t.getEstMinutes(), t.getPriority()))
                .toList();
        return new DispatchPreviewVO(capPerDay, budgetPerDay, weekdayCapMinutes, weekendCapMinutes,
                totalEst, totalCap, weekConflicts, weeks, days,
                outcome.delayed().size(), outcome.soloCount(), delayedTasks, overDeadline, warning);
    }

    /** confirm / resume 共用的下发主流程；resume 时先复活被暂停逻辑删除的投影 */
    private DispatchResultVO doDispatch(StudyPlan locked, boolean resumeMode, LocalDate from) {
        return doDispatch(locked, resumeMode, from, Map.of());
    }

    /**
     * @param baseUsage 该计划在 from 之后已被占用的日容量（恢复/重排时传入，避免与已提前完成的任务叠车）
     */
    private DispatchResultVO doDispatch(StudyPlan locked, boolean resumeMode, LocalDate from,
                                        Map<LocalDate, Integer> baseUsage) {
        LocalDate today = LocalDate.now();
        if (locked.getDeadline() == null || !locked.getDeadline().isAfter(today)) {
            throw new BizException(1012, "截止日期必须晚于今天，请先修改截止日期");
        }

        List<GreedyDispatcher.Candidate> candidates = loadCandidates(locked);
        if (candidates.isEmpty()) {
            if (resumeMode) {
                // 剩余任务都已在今天及以前，无需重新装填，仅恢复状态
                advanceStatus(locked.getId(), StudyPlan.STATUS_CONFIRMED);
                return existingResult(locked);
            }
            throw new BizException(1010, "计划没有任务，请先添加或重新生成");
        }

        Function<LocalDate, Integer> capFn = date -> resolveCap(locked, date);
        Function<LocalDate, Integer> budgetFn = date -> {
            int budget = (int) Math.floor(capFn.apply(date) * newTaskRatio);
            return Math.max(1, budget);
        };

        GreedyDispatcher.Outcome outcome =
                dispatcher.dispatch(candidates, capFn, budgetFn, from, locked.getDeadline(), baseUsage);

        writePlacements(locked, outcome, resumeMode);

        advanceStatus(locked.getId(), StudyPlan.STATUS_CONFIRMED);

        log.info("[Dispatch] planId={} {}完成：排入 {} 条（独占 {}），延期 {} 条",
                locked.getId(), resumeMode ? "恢复" : "确认", outcome.placements().size(),
                outcome.soloCount(), outcome.delayed().size());

        return buildResult(outcome);
    }

    /** startFrom → 装填首日；null 或 TOMORROW 走配置 start-offset-days，TODAY 表示从今天开始 */
    private LocalDate resolveFrom(String startFrom) {
        if ("TODAY".equalsIgnoreCase(startFrom)) {
            return LocalDate.now();
        }
        return LocalDate.now().plusDays(startOffsetDays);
    }

    /** 当前版本下 from 之后未删除投影的日分钟合计 */
    private Map<LocalDate, Integer> activeUsage(StudyPlan plan, LocalDate from) {
        Map<LocalDate, Integer> used = new HashMap<>();
        for (DailyTaskUpsertMapper.DayUsageRow row
                : dailyTaskUpsertMapper.selectActiveUsage(plan.getId(), plan.getCurrentVersion(), from)) {
            used.merge(row.getDate(), row.getMinutes(), Integer::sum);
        }
        return used;
    }

    private StudyPlan lock(StudyPlan plan) {
        StudyPlan locked = studyPlanMapper.selectByIdForUpdate(plan.getId());
        if (locked == null) {
            throw new BizException(1006, "计划不存在或无权限");
        }
        return locked;
    }

    private void advanceStatus(Long planId, String status) {
        StudyPlan update = new StudyPlan();
        update.setId(planId);
        update.setStatus(status);
        studyPlanMapper.updateById(update);
    }

    /** 加载当前版本下待下发的任务 */
    private List<GreedyDispatcher.Candidate> loadCandidates(StudyPlan plan) {
        List<GreedyDispatcher.Candidate> candidates = new ArrayList<>();
        for (PlanTreeService.PhaseWithTasks phase : treeService.loadTree(plan.getId(), plan.getCurrentVersion())) {
            for (PlanTask task : phase.tasks()) {
                if (PlanTask.STATUS_PENDING.equals(task.getStatus())) {
                    candidates.add(new GreedyDispatcher.Candidate(task, phase.phase().getSeq()));
                }
            }
        }
        return candidates;
    }

    /** 状态推进 + daily_task 投影写入（同一事务）；resume 时先复活被逻辑删除的同行 */
    private void writePlacements(StudyPlan plan, GreedyDispatcher.Outcome outcome, boolean reviveDeleted) {
        for (GreedyDispatcher.Placement placement : outcome.placements()) {
            PlanTask task = placement.task();
            task.setStatus(PlanTask.STATUS_DISPENSED);
            task.setDispensedDate(placement.date());
            planTaskMapper.updateById(task);

            if (reviveDeleted) {
                dailyTaskUpsertMapper.revive(task.getId(), placement.date());
            }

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

    /** priority×100 + phaseSeq×10：当天核心任务在前，阶段顺序不乱 */
    private int sortOrderOf(PlanTask task, int phaseSeq) {
        int priority = task.getPriority() == null ? PlanTask.PRIORITY_IMPORTANT : task.getPriority();
        return priority * 100 + phaseSeq * 10;
    }

    private DispatchResultVO buildResult(GreedyDispatcher.Outcome outcome) {
        List<DelayedTaskVO> delayedTasks = outcome.delayed().stream()
                .map(t -> new DelayedTaskVO(t.getTitle(), t.getSubject(),
                        t.getEstMinutes(), t.getPriority()))
                .toList();
        List<LocalDate> dates = new ArrayList<>(outcome.placements().stream()
                .map(GreedyDispatcher.Placement::date).toList());
        LocalDate first = dates.stream().min(LocalDate::compareTo).orElse(null);
        LocalDate last = dates.stream().max(LocalDate::compareTo).orElse(null);
        return new DispatchResultVO(true, outcome.placements().size(),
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
        int delayed = 0;
        LocalDate first = null;
        LocalDate last = null;
        List<DelayedTaskVO> delayedTasks = new ArrayList<>();

        for (PlanTask task : tasks) {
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
        return new DispatchResultVO(false, dispensed, delayed, 0, null, first, last, delayedTasks);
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
