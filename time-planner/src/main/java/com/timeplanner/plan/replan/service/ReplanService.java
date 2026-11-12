package com.timeplanner.plan.replan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.plan.dispatch.CapacityProvider;
import com.timeplanner.plan.dispatch.DailyTaskUpsertMapper;
import com.timeplanner.plan.dispatch.GreedyDispatcher;
import com.timeplanner.plan.dispatch.dto.DelayedTaskVO;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.plan.mapper.PlanPhaseMapper;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.replan.ReplanApiException;
import com.timeplanner.plan.replan.dto.ReplanConfirmRequest;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO;
import com.timeplanner.plan.replan.dto.ReplanResultVO;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO.CuttableTaskVO;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO.DiffSummary;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO.PlacementVO;
import com.timeplanner.plan.replan.dto.ReplanStatsVO;
import com.timeplanner.plan.replan.dto.ReplanVersionVO;
import com.timeplanner.plan.replan.dto.ReplanVersionVO.ReplanLogBrief;
import com.timeplanner.plan.replan.entity.ReplanLog;
import com.timeplanner.plan.replan.mapper.ReplanLogMapper;
import com.timeplanner.plan.replan.mapper.ReplanStatsMapper;
import com.timeplanner.plan.replan.mapper.ReplanStatsMapper.DateMinutesRow;
import com.timeplanner.plan.service.PlanTreeService;
import com.timeplanner.plan.service.PlanTreeService.PhaseWithTasks;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 滚动重排服务（模块 E，R2 只读预览 + R3 原子确认/幂等 + 版本时间线）
 *
 * preview 只算不写：统计摘要 → 候选集 → 禁独占排程 → 优先级裁剪编排 → diff → snapshot hash。
 * confirm（R3）单独实现，事务内归档旧版本 + 插新版本 + 投影替换 + replan_log。
 *
 * 算法口径见《模块E-滚动重排-R1口径与文件清单.md》D1~D9。
 */
@Service
public class ReplanService {

    private static final int WINDOW_DAYS = 14;

    private final PlanTreeService treeService;
    private final PlanTaskMapper planTaskMapper;
    private final PlanPhaseMapper planPhaseMapper;
    private final StudyPlanMapper studyPlanMapper;
    private final DailyTaskUpsertMapper dailyTaskUpsertMapper;
    private final GreedyDispatcher dispatcher;
    private final List<CapacityProvider> capacityProviders;
    private final ReplanStatsMapper statsMapper;
    private final ReplanLogMapper replanLogMapper;
    private final double newTaskRatio;

    public ReplanService(PlanTreeService treeService,
                         PlanTaskMapper planTaskMapper,
                         PlanPhaseMapper planPhaseMapper,
                         StudyPlanMapper studyPlanMapper,
                         DailyTaskUpsertMapper dailyTaskUpsertMapper,
                         GreedyDispatcher dispatcher,
                         List<CapacityProvider> capacityProviders,
                         ReplanStatsMapper statsMapper,
                         ReplanLogMapper replanLogMapper,
                         @Value("${timeplanner.plan.dispatch.new-task-ratio:0.8}") double newTaskRatio) {
        this.treeService = treeService;
        this.planTaskMapper = planTaskMapper;
        this.planPhaseMapper = planPhaseMapper;
        this.studyPlanMapper = studyPlanMapper;
        this.dailyTaskUpsertMapper = dailyTaskUpsertMapper;
        this.dispatcher = dispatcher;
        this.capacityProviders = capacityProviders;
        this.statsMapper = statsMapper;
        this.replanLogMapper = replanLogMapper;
        this.newTaskRatio = newTaskRatio;
    }

    // ===================== R3：原子确认与幂等 =====================

    /**
     * 原子应用预览：锁计划 → 幂等命中检查 → 校验版本并重算 hash → 归档/复制/替换投影 → 推进版本 → 留档。
     * 所有写入在一个事务中，任何一步失败均回滚。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public ReplanResultVO confirm(Long userId, Long planId, ReplanConfirmRequest req) {
        StudyPlan locked = studyPlanMapper.selectByIdForUpdate(planId);
        if (locked == null || !Objects.equals(locked.getUserId(), userId)) {
            throw new BizException(1006, "计划不存在或无权限");
        }

        // 同一请求的网络重试必须先于 baseVersion 检查，否则成功提交后的重试会被误报冲突。
        ReplanLog previous = replanLogMapper.selectByPlanIdRequestId(planId, req.requestId());
        if (previous != null) {
            if (!Objects.equals(previous.getSnapshotHash(), req.snapshotHash())
                    || !Objects.equals(previous.getFromVersion(), req.baseVersion())
                    || !matchesRequestedCuts(previous.getCutTaskIds(), req.cutTaskIds())) {
                throw new ReplanApiException(409, "requestId 已用于其他重排请求");
            }
            return resultForLog(previous, false);
        }

        // 打卡回流写 daily_task 后再写 plan_task；先按相同顺序锁活动投影，冻结快照期间的状态变化。
        for (Long projectionId : dailyTaskUpsertMapper.selectActiveProjectionIds(
                planId, locked.getCurrentVersion())) {
            dailyTaskUpsertMapper.lockActiveProjection(projectionId);
        }

        if (!Objects.equals(locked.getCurrentVersion(), req.baseVersion())) {
            throw new ReplanApiException(409, "计划版本已变化，请刷新重排预览");
        }
        ReplanPreviewVO fresh = preview(locked);
        if (!Objects.equals(fresh.snapshotHash(), req.snapshotHash())) {
            throw new ReplanApiException(409, "计划任务或排期已变化，请刷新重排预览");
        }

        LocalDate today = LocalDate.now();
        LoadResult loaded = loadReplanCandidates(locked, today);
        if (loaded.candidates().isEmpty()) {
            throw new BizException(1015, "当前没有可重排任务");
        }
        Set<Long> requestedCuts = validateRequestedCuts(req.cutTaskIds(), loaded.candidates());
        List<GreedyDispatcher.Candidate> remaining = loaded.candidates().stream()
                .filter(c -> !requestedCuts.contains(c.task().getId())).toList();

        Function<LocalDate, Integer> capFn = date -> resolveCap(locked, date);
        Function<LocalDate, Integer> budgetFn = date ->
                Math.max(1, (int) Math.floor(capFn.apply(date) * newTaskRatio));
        ReplanOutcome outcome = dispatchWithCut(remaining, capFn, budgetFn,
                today.plusDays(1), locked.getDeadline());

        Set<Long> allCutIds = new HashSet<>(requestedCuts);
        outcome.cut().stream().map(PlanTask::getId).forEach(allCutIds::add);
        int fromVersion = locked.getCurrentVersion();
        int toVersion = fromVersion + 1;

        Map<Long, LocalDate> placedBySourceId = outcome.placements().stream()
                .collect(Collectors.toMap(p -> p.task().getId(), GreedyDispatcher.Placement::date));
        Set<Long> delayedIds = outcome.delayed().stream().map(PlanTask::getId).collect(Collectors.toSet());
        Set<Long> skippedIds = new HashSet<>(statsMapper.selectSkippedPlanTaskIds(planId, fromVersion));

        // 先读完整旧树快照；归档 UPDATE 会改写内存重载时的任务状态。
        List<PlanPhase> oldPhases = planPhaseMapper.selectVersion(planId, fromVersion);
        List<PhaseWithTasks> oldTree = treeService.loadTree(planId, fromVersion);
        planTaskMapper.archiveVersion(planId, fromVersion);

        Map<Long, PlanPhase> newPhaseByOldId = new HashMap<>();
        Map<Long, Integer> phaseSeqByNewId = new HashMap<>();
        for (PlanPhase oldPhase : oldPhases) {
            PlanPhase newPhase = new PlanPhase();
            newPhase.setPlanId(planId);
            newPhase.setVersion(toVersion);
            newPhase.setSeq(oldPhase.getSeq());
            newPhase.setName(oldPhase.getName());
            newPhase.setGoal(oldPhase.getGoal());
            planPhaseMapper.insertPhase(newPhase);
            newPhaseByOldId.put(oldPhase.getId(), newPhase);
            phaseSeqByNewId.put(newPhase.getId(), newPhase.getSeq());
        }

        List<ReplanTaskCopy> insertedTasks = new ArrayList<>();
        for (PhaseWithTasks phase : oldTree) {
            PlanPhase newPhase = newPhaseByOldId.get(phase.phase().getId());
            if (newPhase == null) {
                continue;
            }
            for (PlanTask source : phase.tasks()) {
                if (allCutIds.contains(source.getId()) || skippedIds.contains(source.getId())
                        || PlanTask.STATUS_ARCHIVED.equals(source.getStatus())
                        || PlanTask.STATUS_CUT.equals(source.getStatus())) {
                    continue;
                }

                String nextStatus;
                LocalDate nextDate;
                if (PlanTask.STATUS_DONE.equals(source.getStatus())) {
                    nextStatus = PlanTask.STATUS_DONE;
                    nextDate = source.getDispensedDate();
                } else if (placedBySourceId.containsKey(source.getId())) {
                    nextStatus = PlanTask.STATUS_DISPENSED;
                    nextDate = placedBySourceId.get(source.getId());
                } else if (delayedIds.contains(source.getId())) {
                    nextStatus = PlanTask.STATUS_DELAYED;
                    nextDate = null;
                } else {
                    // 当天任务固定留在原投影，不进入新版本的未来排程。
                    continue;
                }

                PlanTask copy = new PlanTask();
                copy.setPlanId(planId);
                copy.setPhaseId(newPhase.getId());
                copy.setVersion(toVersion);
                copy.setSubject(source.getSubject());
                copy.setTitle(source.getTitle());
                copy.setEstMinutes(source.getEstMinutes());
                copy.setPriority(source.getPriority());
                copy.setDispensedDate(nextDate);
                copy.setStatus(nextStatus);
                planTaskMapper.insertReplanTask(copy);
                insertedTasks.add(new ReplanTaskCopy(copy, phaseSeqByNewId.get(newPhase.getId())));
            }
        }

        dailyTaskUpsertMapper.logicalDeleteFutureTodoProjections(planId, fromVersion, today);
        for (ReplanTaskCopy inserted : insertedTasks) {
            PlanTask task = inserted.task();
            if (!PlanTask.STATUS_DISPENSED.equals(task.getStatus())) {
                continue;
            }
            DailyTask projection = new DailyTask();
            projection.setUserId(userId);
            projection.setTaskDate(task.getDispensedDate());
            projection.setTitle(task.getTitle());
            projection.setSource(DailyTask.SOURCE_PLAN);
            projection.setPlanTaskId(task.getId());
            projection.setEstMinutes(task.getEstMinutes());
            projection.setPriority(task.getPriority());
            projection.setStatus(DailyTask.STATUS_TODO);
            projection.setSortOrder(priorityOf(task) * 100 + inserted.phaseSeq() * 10);
            dailyTaskUpsertMapper.upsertPlanTask(projection);
        }

        if (studyPlanMapper.advanceVersion(planId, fromVersion, toVersion) != 1) {
            throw new ReplanApiException(409, "计划版本已变化，请刷新重排预览");
        }

        ReplanLog log = new ReplanLog();
        log.setPlanId(planId);
        log.setRequestId(req.requestId());
        log.setSnapshotHash(req.snapshotHash());
        log.setFromVersion(fromVersion);
        log.setToVersion(toVersion);
        log.setWindowDays(WINDOW_DAYS);
        log.setCompletionRate(fresh.stats().completionRate());
        log.setDelayedCount(fresh.stats().delayedCount());
        log.setResultDoneCount((int) insertedTasks.stream()
                .filter(t -> PlanTask.STATUS_DONE.equals(t.task().getStatus())).count());
        log.setResultDispensedCount((int) insertedTasks.stream()
                .filter(t -> PlanTask.STATUS_DISPENSED.equals(t.task().getStatus())).count());
        log.setResultDelayedCount((int) insertedTasks.stream()
                .filter(t -> PlanTask.STATUS_DELAYED.equals(t.task().getStatus())).count());
        log.setActualDailyMinutes(fresh.stats().actualDailyMinutes());
        log.setCutTaskIds(allCutIds.stream().sorted().toList());
        log.setAdvice(null);
        replanLogMapper.insert(log);

        return new ReplanResultVO(fromVersion, toVersion,
                log.getResultDoneCount(), log.getResultDispensedCount(),
                allCutIds.size(), log.getResultDelayedCount(), true);
    }

    private Set<Long> validateRequestedCuts(List<Long> ids,
                                            List<GreedyDispatcher.Candidate> candidates) {
        if (ids == null || ids.isEmpty()) {
            return Set.of();
        }
        Set<Long> requested = new HashSet<>(ids);
        if (requested.size() != ids.size()) {
            throw new BizException(1014, "裁剪任务不能重复");
        }
        Set<Long> allowed = candidates.stream()
                .filter(c -> priorityOf(c.task()) >= PlanTask.PRIORITY_IMPORTANT)
                .map(c -> c.task().getId()).collect(Collectors.toSet());
        if (!allowed.containsAll(requested)) {
            throw new BizException(1014, "裁剪列表包含不可裁剪或已变化的任务");
        }
        return requested;
    }

    /** 重试携带的额外裁剪必须落在首次提交的裁剪集合内，否则视为同一 requestId 的 payload 被篡改。 */
    private boolean matchesRequestedCuts(List<Long> storedCutIds, List<Long> requestedCutIds) {
        if (requestedCutIds == null || requestedCutIds.isEmpty()) {
            return true;
        }
        return storedCutIds != null && new HashSet<>(storedCutIds).containsAll(requestedCutIds);
    }

    private ReplanResultVO resultForLog(ReplanLog log, boolean isNew) {
        return new ReplanResultVO(log.getFromVersion(), log.getToVersion(),
                valueOrZero(log.getResultDoneCount()), valueOrZero(log.getResultDispensedCount()),
                log.getCutTaskIds() == null ? 0 : log.getCutTaskIds().size(),
                valueOrZero(log.getResultDelayedCount()), isNew);
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    // ===================== R2：只读预览 =====================

    /**
     * 重排预览（只读不落库）：统计摘要 + 候选集 + 禁独占排程 + 裁剪编排 + diff + snapshot hash。
     * 仅 CONFIRMED 可重排；PAUSED 提示先恢复；deadline 必须晚于今天。
     */
    public ReplanPreviewVO preview(StudyPlan plan) {
        if (!StudyPlan.STATUS_CONFIRMED.equals(plan.getStatus())) {
            if (StudyPlan.STATUS_PAUSED.equals(plan.getStatus())) {
                throw new BizException(1009, "已暂停计划请先恢复再重排");
            }
            throw new BizException(1009, "当前状态不支持重排");
        }
        LocalDate today = LocalDate.now();
        if (plan.getDeadline() == null || !plan.getDeadline().isAfter(today)) {
            throw new BizException(1012, "截止日期必须晚于今天，请先修改截止日期");
        }

        ReplanStatsVO stats = buildStats(plan, today);
        LoadResult loaded = loadReplanCandidates(plan, today);

        // 候选空：返回空预览（保留 stats 与 doneKept/skipped 口径）
        if (loaded.candidates().isEmpty()) {
            DiffSummary emptyDiff = new DiffSummary(0, 0, 0, 0, 0, loaded.doneKept(), loaded.skippedCount());
            String hash = snapshotHash(List.of(), List.of(), Set.of());
            return new ReplanPreviewVO(plan.getCurrentVersion(), hash, stats, 0,
                    List.of(), List.of(), List.of(), emptyDiff, List.of(),
                    false, null, "无可重排任务，所有任务已完成、当天进行中或已跳过");
        }

        Function<LocalDate, Integer> capFn = date -> resolveCap(plan, date);
        Function<LocalDate, Integer> budgetFn = date ->
                Math.max(1, (int) Math.floor(capFn.apply(date) * newTaskRatio));
        LocalDate from = today.plusDays(1); // 方案 §5：候选任务从明天起排

        ReplanOutcome outcome = dispatchWithCut(loaded.candidates(), capFn, budgetFn, from, plan.getDeadline());

        DiffSummary diff = buildDiff(loaded.candidates(), outcome, loaded.doneKept(), loaded.skippedCount(), today);

        List<CuttableTaskVO> cuttable = loaded.candidates().stream()
                .filter(c -> priorityOf(c.task()) >= PlanTask.PRIORITY_IMPORTANT)
                .map(c -> new CuttableTaskVO(c.task().getId(), c.task().getTitle(),
                        priorityOf(c.task()), estOf(c.task())))
                .toList();

        // 原下发日期映射：用于标注每条 placement 的变更原因（KEPT/MOVED/REJOINED）
        // 注意：dispensedDate 可能为 null（延期未下发任务），Collectors.toMap 不允许 null 值，故用 HashMap
        Map<Long, LocalDate> originalDate = new HashMap<>();
        for (var c : loaded.candidates()) {
            originalDate.put(c.task().getId(), c.task().getDispensedDate());
        }

        List<PlacementVO> placements = outcome.placements().stream()
                .map(p -> {
                    Long tid = p.task().getId();
                    LocalDate origDate = originalDate.get(tid);
                    String reason;
                    if (origDate == null) {
                        reason = "REJOINED";
                    } else if (origDate.equals(p.date())) {
                        reason = "KEPT";
                    } else {
                        reason = "MOVED";
                    }
                    return new PlacementVO(tid, p.task().getTitle(), p.task().getSubject(),
                            p.task().getEstMinutes(), priorityOf(p.task()), p.date(),
                            PlanTask.STATUS_DISPENSED, reason, origDate);
                })
                .toList();

        List<DelayedTaskVO> delayed = outcome.delayed().stream()
                .map(t -> new DelayedTaskVO(t.getTitle(), t.getSubject(), t.getEstMinutes(), t.getPriority()))
                .toList();

        // 目标风险：核心任务(P1)被延期时提示可能影响目标达成
        long p1Delayed = outcome.delayed().stream()
                .filter(t -> t.getPriority() != null && t.getPriority() == PlanTask.PRIORITY_CORE)
                .count();
        boolean goalAtRisk = p1Delayed > 0;
        String goalRiskText = goalAtRisk
                ? String.format("本次重排有 %d 个核心任务延期，可能影响目标按期达成，建议延长截止日期或增加可投入时间。", p1Delayed)
                : null;

        Set<Long> cutIds = outcome.cut().stream().map(PlanTask::getId).collect(Collectors.toSet());
        String hash = snapshotHash(loaded.candidates(), outcome.placements(), cutIds);

        // 禁独占后 placements 中每条都满足 loaded+est<=cap，overCapacityDays 恒空（字段保留供未来"允许独占+超容量标记"口子）
        List<LocalDate> overCapacityDays = List.of();

        String warning = buildWarning(outcome);

        return new ReplanPreviewVO(plan.getCurrentVersion(), hash, stats, loaded.candidates().size(),
                placements, cuttable, delayed, diff, overCapacityDays, goalAtRisk, goalRiskText, warning);
    }

    // ===================== 版本时间线 =====================

    /**
     * 版本列表（从 plan_task 按 version 派生 + replan_log 时间线）。
     * version=1 无 replan_log（首次确认）；后续版本对应一次重排留档。
     */
    public List<ReplanVersionVO> versions(StudyPlan plan) {
        List<PlanTask> all = planTaskMapper.selectList(new QueryWrapper<PlanTask>()
                .eq("plan_id", plan.getId()).orderByAsc("version"));
        Map<Integer, List<PlanTask>> byVersion = all.stream()
                .collect(Collectors.groupingBy(PlanTask::getVersion));

        List<ReplanLog> timeline = replanLogMapper.selectTimelineByPlanId(plan.getId());
        Map<Integer, ReplanLog> logByToVersion = timeline.stream()
                .collect(Collectors.toMap(ReplanLog::getToVersion, l -> l, (a, b) -> a));
        Map<Integer, ReplanLog> logByFromVersion = timeline.stream()
                .collect(Collectors.toMap(ReplanLog::getFromVersion, l -> l, (a, b) -> a));

        List<ReplanVersionVO> result = new ArrayList<>();
        for (Integer ver : byVersion.keySet().stream().sorted().toList()) {
            List<PlanTask> tasks = byVersion.get(ver);
            int liveDoneCount = (int) tasks.stream()
                    .filter(t -> PlanTask.STATUS_DONE.equals(t.getStatus())).count();
            LocalDateTime createdAt = tasks.stream()
                    .map(PlanTask::getCreatedAt).filter(Objects::nonNull)
                    .min(LocalDateTime::compareTo).orElse(null);
            ReplanLog log = logByToVersion.get(ver);
            ReplanLog doneSnapshot = log != null ? log : logByFromVersion.get(ver);
            int doneCount = doneSnapshot != null && doneSnapshot.getResultDoneCount() != null
                    ? doneSnapshot.getResultDoneCount() : liveDoneCount;
            ReplanLogBrief brief = log == null ? null : new ReplanLogBrief(
                    log.getFromVersion(), log.getToVersion(), log.getWindowDays(),
                    log.getCompletionRate(), log.getDelayedCount(),
                    log.getActualDailyMinutes(), log.getCreatedAt());
            result.add(new ReplanVersionVO(ver, createdAt, tasks.size(), doneCount,
                    ver.equals(plan.getCurrentVersion()), brief));
        }
        return result;
    }

    // ===================== 候选集加载（方案 §5） =====================

    /** 候选集 + 固定项计数（DONE 保留、SKIPPED 排除） */
    private LoadResult loadReplanCandidates(StudyPlan plan, LocalDate today) {
        List<PhaseWithTasks> tree = treeService.loadTree(plan.getId(), plan.getCurrentVersion());
        Set<Long> skipped = new HashSet<>(statsMapper.selectSkippedPlanTaskIds(plan.getId(), plan.getCurrentVersion()));

        List<GreedyDispatcher.Candidate> candidates = new ArrayList<>();
        int doneKept = 0;
        int skippedCount = 0;
        for (PhaseWithTasks phase : tree) {
            int seq = phase.phase().getSeq();
            for (PlanTask task : phase.tasks()) {
                if (PlanTask.STATUS_DONE.equals(task.getStatus())) {
                    doneKept++;
                    continue;
                }
                if (skipped.contains(task.getId())) {
                    skippedCount++;
                    continue;
                }
                if (PlanTask.STATUS_CUT.equals(task.getStatus())
                        || PlanTask.STATUS_ARCHIVED.equals(task.getStatus())) {
                    continue;
                }
                // PENDING / DELAYED 入候选
                if (PlanTask.STATUS_PENDING.equals(task.getStatus())
                        || PlanTask.STATUS_DELAYED.equals(task.getStatus())) {
                    candidates.add(new GreedyDispatcher.Candidate(task, seq));
                    continue;
                }
                // DISPENSED：当天固定不动；过去逾期与未来未完成都入候选重排
                if (PlanTask.STATUS_DISPENSED.equals(task.getStatus())) {
                    if (task.getDispensedDate() != null && task.getDispensedDate().equals(today)) {
                        continue;
                    }
                    candidates.add(new GreedyDispatcher.Candidate(task, seq));
                }
            }
        }
        return new LoadResult(candidates, doneKept, skippedCount);
    }

    // ===================== 裁剪编排（方案 §6 step 5） =====================

    /**
     * 禁独占排程 + 优先级裁剪：
     * 1. 全量 dispatch(allowSolo=false)
     * 2. 若有 delayed 且含 P3 → 裁掉 delayed 的 P3，重算
     * 3. 若仍有 delayed 且含 P2 → 裁掉 delayed 的 P2，重算
     * 4. 剩余 delayed 全 P1（不可裁，显著提示）
     * 批量裁同优先级 delayed 等价于"逐项裁到该优先级 delayed 清空"，符合方案精神。
     */
    private ReplanOutcome dispatchWithCut(List<GreedyDispatcher.Candidate> candidates,
                                          Function<LocalDate, Integer> capFn,
                                          Function<LocalDate, Integer> budgetFn,
                                          LocalDate from, LocalDate deadline) {
        List<GreedyDispatcher.Candidate> remaining = new ArrayList<>(candidates);
        List<PlanTask> cut = new ArrayList<>();

        GreedyDispatcher.Outcome outcome =
                dispatcher.dispatch(remaining, capFn, budgetFn, from, deadline, Map.of(), false);

        // 裁 P3 delayed
        List<PlanTask> p3Delayed = outcome.delayed().stream()
                .filter(t -> priorityOf(t) == PlanTask.PRIORITY_OPTIONAL).toList();
        if (!p3Delayed.isEmpty()) {
            Set<Long> cutIds = p3Delayed.stream().map(PlanTask::getId).collect(Collectors.toSet());
            cut.addAll(p3Delayed);
            remaining = remaining.stream()
                    .filter(c -> !cutIds.contains(c.task().getId())).toList();
            outcome = dispatcher.dispatch(remaining, capFn, budgetFn, from, deadline, Map.of(), false);
        }

        // 裁 P2 delayed
        List<PlanTask> p2Delayed = outcome.delayed().stream()
                .filter(t -> priorityOf(t) == PlanTask.PRIORITY_IMPORTANT).toList();
        if (!p2Delayed.isEmpty()) {
            Set<Long> cutIds = p2Delayed.stream().map(PlanTask::getId).collect(Collectors.toSet());
            cut.addAll(p2Delayed);
            remaining = remaining.stream()
                    .filter(c -> !cutIds.contains(c.task().getId())).toList();
            outcome = dispatcher.dispatch(remaining, capFn, budgetFn, from, deadline, Map.of(), false);
        }

        return new ReplanOutcome(outcome.placements(), outcome.delayed(), cut);
    }

    // ===================== diff（方案 §7） =====================

    private DiffSummary buildDiff(List<GreedyDispatcher.Candidate> candidates,
                                  ReplanOutcome outcome, int doneKept, int skippedCount,
                                  LocalDate today) {
        Map<Long, LocalDate> newDates = new HashMap<>();
        for (GreedyDispatcher.Placement p : outcome.placements()) {
            newDates.put(p.task().getId(), p.date());
        }

        int keptDate = 0;
        int moved = 0;
        int rejoined = 0;
        for (GreedyDispatcher.Candidate c : candidates) {
            PlanTask t = c.task();
            LocalDate newDate = newDates.get(t.getId());
            if (newDate == null) {
                continue; // 未排入（cut 或 P1 delayed）
            }
            boolean wasDelayed = PlanTask.STATUS_DELAYED.equals(t.getStatus());
            boolean wasOverdue = t.getDispensedDate() != null && t.getDispensedDate().isBefore(today);
            if (wasDelayed || wasOverdue) {
                rejoined++;
            } else if (t.getDispensedDate() != null && t.getDispensedDate().equals(newDate)) {
                keptDate++;
            } else {
                moved++;
            }
        }
        return new DiffSummary(keptDate, moved, rejoined, outcome.cut().size(),
                outcome.delayed().size(), doneKept, skippedCount);
    }

    // ===================== 14 天统计摘要（方案 §4） =====================

    private ReplanStatsVO buildStats(StudyPlan plan, LocalDate today) {
        LocalDate windowStart = today.minusDays(WINDOW_DAYS - 1);

        List<PlanTask> tasks = planTaskMapper.selectList(new QueryWrapper<PlanTask>()
                .eq("plan_id", plan.getId())
                .eq("version", plan.getCurrentVersion())
                .ne("status", PlanTask.STATUS_ARCHIVED));

        int dueCount = 0;
        int doneCount = 0;
        int delayedCount = 0;
        for (PlanTask t : tasks) {
            if (PlanTask.STATUS_CUT.equals(t.getStatus())) {
                continue;
            }
            LocalDate d = t.getDispensedDate();
            boolean inWindow = d != null && !d.isBefore(windowStart) && !d.isAfter(today);
            boolean overdue = d != null && d.isBefore(today) && !PlanTask.STATUS_DONE.equals(t.getStatus());
            boolean delayed = PlanTask.STATUS_DELAYED.equals(t.getStatus());
            if (inWindow || overdue || delayed) {
                dueCount++;
                if (PlanTask.STATUS_DONE.equals(t.getStatus())) {
                    doneCount++;
                }
                if (delayed || overdue) {
                    delayedCount++;
                }
            }
        }

        List<DateMinutesRow> rows = statsMapper.selectStudyMinutesByDate(
                plan.getUserId(), windowStart, today);
        int totalMinutes = rows.stream().mapToInt(DateMinutesRow::getMinutes).sum();
        int recordDays = rows.size();
        int sampleDays = (int) ChronoUnit.DAYS.between(windowStart, today) + 1;
        int actualDaily = recordDays > 0 ? totalMinutes / recordDays : 0;

        BigDecimal rate = dueCount > 0
                ? BigDecimal.valueOf(doneCount).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(dueCount), 2, RoundingMode.HALF_UP)
                : null;

        return new ReplanStatsVO(windowStart, today, sampleDays, recordDays,
                dueCount, doneCount, rate, delayedCount, actualDaily);
    }

    // ===================== snapshot hash（方案 §7，D8） =====================

    /**
     * SHA-256 over「候选 id 集（升序）+ 排期结果(taskId→date) + 裁剪 id 集」。
     * confirm 时 FOR UPDATE 锁后重算比对，不一致返回 409 业务码。
     */
    private String snapshotHash(List<GreedyDispatcher.Candidate> candidates,
                                List<GreedyDispatcher.Placement> placements,
                                Set<Long> cutIds) {
        String cand = candidates.stream()
                .map(c -> c.task().getId()).sorted().map(String::valueOf)
                .collect(Collectors.joining(","));
        String place = placements.stream()
                .sorted(Comparator.comparing(p -> p.task().getId()))
                .map(p -> p.task().getId() + ":" + p.date())
                .collect(Collectors.joining(","));
        String cut = cutIds.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
        String payload = cand + "|" + place + "|" + cut;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    // ===================== 容量兜底链（与 DispatchService 一致） =====================

    private int resolveCap(StudyPlan plan, LocalDate date) {
        for (CapacityProvider provider : capacityProviders) {
            int cap = provider.capOf(plan.getUserId(), plan, date);
            if (cap > 0) {
                return cap;
            }
        }
        throw new BizException(1011, "无法确定每日学习容量，请检查每周投入设置");
    }

    private String buildWarning(ReplanOutcome outcome) {
        String warning = null;
        if (!outcome.delayed().isEmpty()) {
            warning = String.format("有 %d 个优先级1任务装不进截止日期，建议延长截止日期或提高每周可投入时间。",
                    outcome.delayed().size());
        }
        if (!outcome.cut().isEmpty()) {
            String cutMsg = String.format("建议裁剪 %d 个低优先级任务（P2/P3），可在预览中勾选确认。",
                    outcome.cut().size());
            warning = warning == null ? cutMsg : warning + cutMsg;
        }
        return warning;
    }

    private int priorityOf(PlanTask task) {
        return task.getPriority() == null ? PlanTask.PRIORITY_IMPORTANT : task.getPriority();
    }

    private int estOf(PlanTask task) {
        return task.getEstMinutes() == null ? 0 : task.getEstMinutes();
    }

    // ===================== 内部记录 =====================

    private record LoadResult(List<GreedyDispatcher.Candidate> candidates, int doneKept, int skippedCount) {
    }

    /** 裁剪编排结果：placements=已排入，delayed=P1未排入，cut=P2/P3被裁 */
    private record ReplanOutcome(List<GreedyDispatcher.Placement> placements,
                                 List<PlanTask> delayed,
                                 List<PlanTask> cut) {
    }

    private record ReplanTaskCopy(PlanTask task, int phaseSeq) {
    }
}
