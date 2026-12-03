package com.timeplanner.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.timeplanner.common.BizException;
import com.timeplanner.dto.*;
import com.timeplanner.entity.CheckinStat;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.entity.DailyTaskSegment;
import com.timeplanner.mapper.CheckinStatMapper;
import com.timeplanner.mapper.DailyTaskMapper;
import com.timeplanner.mapper.DailyTaskSegmentMapper;
import com.timeplanner.mapper.TimeBlockMapper;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 每日任务服务。
 *
 * 关于"任务拆分"的两种历史并存：
 *   旧版（遗留）：DailyTaskService.split() 把原任务缩为第一段，其余段 insert 为独立 MANUAL 任务，
 *              标题追加 "(第N部分)"，无父子关联。拆分后统计任务数会被放大。
 *   新版（spec.md 定义）：主任务 + daily_task_segment 分段子项。主任务 estMinutes 恒等于分段之和；
 *              分段独立打卡、状态推导主任务；统计只数主任务（CheckinStatService 一行不改）。
 *              旧版拆分产物保持原样不迁移。
 */
@Service
public class DailyTaskService {

    private static final int HISTORY_DAYS = 7;

    /** 热力档位分界：完成率 < 50 为少量，< 100 为一般，100 为很棒 */
    private static final BigDecimal LEVEL_MID = new BigDecimal("50");

    private final DailyTaskMapper dailyTaskMapper;
    private final DailyTaskSegmentMapper segmentMapper;
    private final CheckinStatService checkinStatService;
    private final PlanTaskMapper planTaskMapper;
    private final CheckinStatMapper checkinStatMapper;
    private final TimeBlockMapper timeBlockMapper;

    public DailyTaskService(DailyTaskMapper dailyTaskMapper,
                            DailyTaskSegmentMapper segmentMapper,
                            CheckinStatService checkinStatService,
                            PlanTaskMapper planTaskMapper,
                            CheckinStatMapper checkinStatMapper,
                            TimeBlockMapper timeBlockMapper) {
        this.dailyTaskMapper = dailyTaskMapper;
        this.segmentMapper = segmentMapper;
        this.checkinStatService = checkinStatService;
        this.planTaskMapper = planTaskMapper;
        this.checkinStatMapper = checkinStatMapper;
        this.timeBlockMapper = timeBlockMapper;
    }

    // -------------------------------------------------------------------- 查询
    /** 按日期查询（手工在前按排序号，计划任务同样按排序号）；join 带出来源计划信息供卡片副标题显示。
     * 批量回填 segments（IN taskId... 一次性查，按 taskId 分组）。*/
    public List<DailyTaskVO> list(Long userId, LocalDate date) {
        List<DailyTaskVO> list = dailyTaskMapper.listByDate(userId, date);
        fillSegments(list);
        return list;
    }

    /** 打卡月历：当月任务明细。按 spec：不回填 segments。 */
    public DailyCalendarVO calendar(Long userId, String month) {
        YearMonth ym = parseMonth(month);

        List<DailyTaskVO> tasks = dailyTaskMapper.listByRange(userId, ym.atDay(1), ym.atEndOfMonth());
        Map<LocalDate, List<DailyTaskVO>> byDate = new TreeMap<>();
        tasks.forEach(t -> byDate.computeIfAbsent(t.getTaskDate(), k -> new ArrayList<>()).add(t));

        DailyCalendarVO vo = new DailyCalendarVO();
        vo.setMonth(month);
        vo.setDays(byDate.entrySet().stream().map(e -> {
            DailyCalendarVO.DayTasks day = new DailyCalendarVO.DayTasks();
            day.setDate(e.getKey());
            day.setTasks(e.getValue());
            return day;
        }).toList());
        return vo;
    }

    /**
     * 打卡热力日历：当月每日档位 + 汇总。
     * days 直接读 checkin_stat 月度快照（该表只保留有任务的日子），未来日期不会产生快照；
     * summary 的长连续与累计时长均为全历史口径，聚合下推到 SQL。
     */
    public CheckinMonthSummaryVO checkinSummary(Long userId, String month) {
        YearMonth ym = parseMonth(month);
        List<CheckinStat> rows = checkinStatMapper.selectMonthStats(userId, ym.atDay(1), ym.atEndOfMonth());

        List<CheckinMonthSummaryVO.DaySummary> days = rows.stream().map(row -> {
            CheckinMonthSummaryVO.DaySummary day = new CheckinMonthSummaryVO.DaySummary();
            day.setDate(row.getStatDate());
            day.setTotalCount(row.getTotalCount());
            day.setDoneCount(row.getDoneCount());
            day.setCompletionRate(row.getCompletionRate());
            day.setLevel(levelOf(row.getDoneCount(), row.getCompletionRate()));
            return day;
        }).toList();

        Integer longest = checkinStatMapper.selectMaxStreakEver(userId);
        Integer total = timeBlockMapper.selectTotalMinutes(userId);

        CheckinMonthSummaryVO.Summary summary = new CheckinMonthSummaryVO.Summary();
        summary.setCheckinDays((int) rows.stream()
                .filter(r -> r.getDoneCount() != null && r.getDoneCount() > 0)
                .count());
        summary.setLongestStreak(longest == null ? 0 : longest);
        summary.setTotalMinutes(total == null ? 0 : total);

        CheckinMonthSummaryVO vo = new CheckinMonthSummaryVO();
        vo.setMonth(month);
        vo.setDays(days);
        vo.setSummary(summary);
        return vo;
    }

    /** 解析 yyyy-MM 月份参数，非法格式统一抛 1009 */
    private YearMonth parseMonth(String month) {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            throw new BizException(1009, "月份参数不合法，格式应为 yyyy-MM");
        }
        try {
            return YearMonth.parse(month);
        } catch (Exception e) {
            throw new BizException(1009, "月份参数不合法，格式应为 yyyy-MM");
        }
    }

    /** 热力档位：done=0 → 0；rate<50 → 1；rate<100 → 2；rate=100 → 3 */
    private int levelOf(Integer doneCount, BigDecimal rate) {
        if (doneCount == null || doneCount == 0) {
            return 0;
        }
        BigDecimal r = rate == null ? BigDecimal.ZERO : rate;
        if (r.compareTo(LEVEL_MID) < 0) {
            return 1;
        }
        if (r.compareTo(BigDecimal.valueOf(100)) < 0) {
            return 2;
        }
        return 3;
    }

    // -------------------------------------------------------------------- 新增手工任务
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO create(Long userId, DailyTaskRequest req) {
        DailyTask task = new DailyTask();
        task.setUserId(userId);
        task.setTaskDate(req.getTaskDate());
        task.setTitle(req.getTitle().trim());
        task.setSource(DailyTask.SOURCE_MANUAL);
        task.setPlanTaskId(null);
        task.setEstMinutes(req.getEstMinutes());
        task.setPriority(req.getPriority());
        task.setStatus(DailyTask.STATUS_TODO);
        task.setSortOrder(req.getSortOrder() == null ? 0 : req.getSortOrder());
        dailyTaskMapper.insert(task);
        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(task);
    }

    // -------------------------------------------------------------------- 修改（仅 MANUAL；已拆分任务 estMinutes 不可改）
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO update(Long userId, Long id, DailyTaskRequest req) {
        DailyTask task = getOwned(userId, id);
        if (DailyTask.SOURCE_PLAN.equals(task.getSource())) {
            throw new BizException(1008, "计划任务内容由学习计划模块维护，每日清单仅支持状态变更");
        }
        // I6：已拆分任务的 estMinutes 不可改
        if (hasSegments(id) && !Objects.equals(req.getEstMinutes(), task.getEstMinutes())) {
            throw new BizException(1013, "已拆分任务的预估时长由分段决定，不可修改；请先调整分段或取消拆分");
        }
        LocalDate oldDate = task.getTaskDate();
        task.setTaskDate(req.getTaskDate());
        task.setTitle(req.getTitle().trim());
        task.setEstMinutes(req.getEstMinutes());
        task.setPriority(req.getPriority());
        if (req.getSortOrder() != null) {
            task.setSortOrder(req.getSortOrder());
        }
        dailyTaskMapper.updateById(task);

        LocalDate from = oldDate.isBefore(req.getTaskDate()) ? oldDate : req.getTaskDate();
        checkinStatService.recalcRange(userId, from);
        return toVO(task);
    }

    // -------------------------------------------------------------------- 顺延
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO defer(Long userId, Long id, LocalDate targetDate) {
        if (targetDate == null) {
            throw new BizException(1013, "顺延目标日期不能为空");
        }
        DailyTask task = getOwned(userId, id);
        LocalDate oldDate = task.getTaskDate();
        if (targetDate.equals(oldDate)) {
            return toVO(task);
        }
        task.setTaskDate(targetDate);
        dailyTaskMapper.updateById(task);

        if (DailyTask.SOURCE_PLAN.equals(task.getSource()) && task.getPlanTaskId() != null) {
            PlanTask planTask = planTaskMapper.selectById(task.getPlanTaskId());
            if (planTask != null) {
                planTask.setDispensedDate(targetDate);
                planTaskMapper.updateById(planTask);
            }
        }

        LocalDate from = oldDate.isBefore(targetDate) ? oldDate : targetDate;
        checkinStatService.recalcRange(userId, from);
        return toVO(task);
    }

    // -------------------------------------------------------------------- 任务拆分（新版：主任务 + 分段子项）
    /** 拆分任务（I1：主任务 estMinutes 不变；I2：仅 MANUAL；I3：段数 2-10、每段 ≥10、合计 == 时长）。 */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO split(Long userId, Long id, List<Integer> splitMinutes) {
        DailyTask task = getOwned(userId, id);
        validateSplitMinutes(task, splitMinutes);

        // 已拆分的任务再拆 → 1013
        if (hasSegments(id)) {
            throw new BizException(1013, "任务已拆分，请使用调整拆分");
        }

        // I1：插入分段；主任务 estMinutes 不变
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < splitMinutes.size(); i++) {
            DailyTaskSegment seg = new DailyTaskSegment();
            seg.setTaskId(id);
            seg.setSeq(i + 1);
            seg.setEstMinutes(splitMinutes.get(i));
            seg.setStatus(DailyTaskSegment.STATUS_TODO);
            seg.setCompletedAt(null);
            segmentMapper.insert(seg);
        }

        // I4：全 TODO → 主任务置 TODO
        task.setStatus(DailyTask.STATUS_TODO);
        task.setCompletedAt(null);
        dailyTaskMapper.updateActiveStatus(id, userId, DailyTask.STATUS_TODO, null);

        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(task);
    }

    /** 调整拆分：已有分段重新分配。存在已完成分段 → 1013。先删后插。 */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO adjustSplit(Long userId, Long id, List<Integer> splitMinutes) {
        DailyTask task = getOwned(userId, id);
        validateSplitMinutes(task, splitMinutes);

        List<DailyTaskSegment> existing = loadSegments(id);
        if (existing.isEmpty()) {
            throw new BizException(1013, "任务尚未拆分，请先执行拆分");
        }
        boolean anyDone = existing.stream().anyMatch(s -> DailyTaskSegment.STATUS_DONE.equals(s.getStatus()));
        if (anyDone) {
            throw new BizException(1013, "已有完成的分段，请先取消该分段的完成状态再调整");
        }

        // 先删后插，seq 从 1 重编
        segmentMapper.delete(Wrappers.<DailyTaskSegment>query()
                .eq("task_id", id));

        for (int i = 0; i < splitMinutes.size(); i++) {
            DailyTaskSegment seg = new DailyTaskSegment();
            seg.setTaskId(id);
            seg.setSeq(i + 1);
            seg.setEstMinutes(splitMinutes.get(i));
            seg.setStatus(DailyTaskSegment.STATUS_TODO);
            seg.setCompletedAt(null);
            segmentMapper.insert(seg);
        }

        syncParentStatus(task);
        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(getOwned(userId, id));
    }

    /** 取消拆分（合并）：物理删除分段行；主任务状态按原分段真实状态重新推导。 */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO mergeSplit(Long userId, Long id) {
        DailyTask task = getOwned(userId, id);
        List<DailyTaskSegment> segs = loadSegments(id);
        if (segs.isEmpty()) {
            throw new BizException(1013, "任务尚未拆分，无需取消拆分");
        }

        // 物理删除
        segmentMapper.delete(Wrappers.<DailyTaskSegment>query()
                .eq("task_id", id));

        // 按原分段真实状态推导主任务
        boolean allDone = segs.stream().allMatch(s -> DailyTaskSegment.STATUS_DONE.equals(s.getStatus()));
        LocalDateTime completedAt = allDone
                ? segs.stream()
                        .map(DailyTaskSegment::getCompletedAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(LocalDateTime.now())
                : null;
        String newStatus = allDone ? DailyTask.STATUS_DONE : DailyTask.STATUS_TODO;
        dailyTaskMapper.updateActiveStatus(id, userId, newStatus, completedAt);

        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(getOwned(userId, id));
    }

    /** 单段打卡：TODO / DONE 切换。非法 status → 1009；分段不属该任务 → 1006。 */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO changeSegmentStatus(Long userId, Long id, Long segmentId, String status) {
        // 非法 status
        if (!DailyTaskSegment.STATUS_TODO.equals(status)
                && !DailyTaskSegment.STATUS_DONE.equals(status)) {
            throw new BizException(1009, "分段状态不合法，仅支持 TODO / DONE");
        }
        // 归属校验
        DailyTaskSegment seg = segmentMapper.selectById(segmentId);
        if (seg == null || !Objects.equals(seg.getTaskId(), id)) {
            throw new BizException(1006, "分段不存在或不属于当前任务");
        }
        DailyTask owner = getOwned(userId, id); // 额外校验 userId 归属

        LocalDateTime completedAt = DailyTaskSegment.STATUS_DONE.equals(status) ? LocalDateTime.now() : null;
        seg.setStatus(status);
        seg.setCompletedAt(completedAt);
        segmentMapper.updateById(seg);

        // I4：按分段重新推导主任务状态
        syncParentStatus(owner);

        checkinStatService.recalcRange(userId, owner.getTaskDate());
        return toVO(getOwned(userId, id));
    }

    // -------------------------------------------------------------------- 缩短
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO shorten(Long userId, Long id, Integer newMinutes) {
        if (newMinutes == null || newMinutes < 10) {
            throw new BizException(1013, "缩短后时长至少 10 分钟");
        }
        DailyTask task = getOwned(userId, id);
        if (hasSegments(id)) {
            throw new BizException(1013, "已拆分任务不可单独缩短时长，请调整拆分");
        }
        if (newMinutes >= task.getEstMinutes()) {
            throw new BizException(1013, "缩短后时长必须小于当前时长");
        }
        task.setEstMinutes(newMinutes);
        dailyTaskMapper.updateById(task);

        if (DailyTask.SOURCE_PLAN.equals(task.getSource()) && task.getPlanTaskId() != null) {
            PlanTask planTask = planTaskMapper.selectById(task.getPlanTaskId());
            if (planTask != null) {
                planTask.setEstMinutes(newMinutes);
                planTaskMapper.updateById(planTask);
            }
        }
        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(task);
    }

    // -------------------------------------------------------------------- 删除（级联物理删分段）
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long id) {
        DailyTask task = getOwned(userId, id);
        if (DailyTask.SOURCE_PLAN.equals(task.getSource())) {
            throw new BizException(1008, "计划任务由学习计划模块维护，每日清单不支持删除");
        }
        // 级联物理删除分段（无论是否真的有，delete by 条件语句不会报错）
        segmentMapper.delete(Wrappers.<DailyTaskSegment>query()
                .eq("task_id", id));
        dailyTaskMapper.deleteById(id);
        checkinStatService.recalcRange(userId, task.getTaskDate());
    }

    // -------------------------------------------------------------------- 状态变更（打卡 / 撤销 / 跳过）：I5 已拆分任务的三分支级联
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO changeStatus(Long userId, Long id, String status) {
        if (!DailyTask.STATUS_TODO.equals(status)
                && !DailyTask.STATUS_DONE.equals(status)
                && !DailyTask.STATUS_SKIPPED.equals(status)) {
            throw new BizException(1009, "状态不合法，仅支持 TODO / DONE / SKIPPED");
        }
        DailyTask task = getOwned(userId, id);
        String prevStatus = task.getStatus();
        boolean segmented = hasSegments(id);

        LocalDateTime now = LocalDateTime.now();

        if (DailyTask.STATUS_SKIPPED.equals(status)) {
            // SKIPPED 分支：主任务置跳过；分段不动；不调 syncParentStatus
            dailyTaskMapper.updateActiveStatus(id, userId, DailyTask.STATUS_SKIPPED, null);
            task.setStatus(DailyTask.STATUS_SKIPPED);
            task.setCompletedAt(null);
        } else if (DailyTask.STATUS_DONE.equals(status)) {
            dailyTaskMapper.updateActiveStatus(id, userId, DailyTask.STATUS_DONE, now);
            task.setStatus(DailyTask.STATUS_DONE);
            task.setCompletedAt(now);
            if (segmented) {
                // DONE：全分段级联置 DONE
                segmentMapper.update(null, Wrappers.<DailyTaskSegment>update()
                        .eq("task_id", id)
                        .set("status", DailyTaskSegment.STATUS_DONE)
                        .set("completed_at", now));
            }
        } else {
            // TODO 分支
            dailyTaskMapper.updateActiveStatus(id, userId, DailyTask.STATUS_TODO, null);
            task.setStatus(DailyTask.STATUS_TODO);
            task.setCompletedAt(null);
            if (segmented) {
                if (DailyTask.STATUS_DONE.equals(prevStatus)) {
                    // 原 DONE → 撤销完成：全分段置 TODO，清空 completedAt
                    segmentMapper.update(null, Wrappers.<DailyTaskSegment>update()
                            .eq("task_id", id)
                            .set("status", DailyTaskSegment.STATUS_TODO)
                            .set("completed_at", null));
                } else if (DailyTask.STATUS_SKIPPED.equals(prevStatus)) {
                    // 原 SKIPPED → 取消跳过：分段不动，按 I4 由分段重新推导主任务
                    DailyTask fresh = getOwned(userId, id);
                    syncParentStatus(fresh);
                }
            }
        }

        // 计划任务回流（唯一入口，覆盖 DONE / TODO；SKIPPED 已 return 不进来）
        if (!DailyTask.STATUS_SKIPPED.equals(status)
                && DailyTask.SOURCE_PLAN.equals(task.getSource())
                && task.getPlanTaskId() != null) {
            PlanTask planTask = planTaskMapper.selectById(task.getPlanTaskId());
            if (planTask != null && (PlanTask.STATUS_DISPENSED.equals(planTask.getStatus())
                    || PlanTask.STATUS_DONE.equals(planTask.getStatus()))) {
                planTaskMapper.updateStatusByDailyTask(task.getPlanTaskId(),
                        DailyTask.STATUS_DONE.equals(status) ? PlanTask.STATUS_DONE : PlanTask.STATUS_DISPENSED);
            }
        }

        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(getOwned(userId, id));
    }

    // -------------------------------------------------------------------- 统计
    public DailyStatsVO stats(Long userId, LocalDate date) {
        DailyDayStatVO today = checkinStatService.computeDayStat(userId, date);

        DailyStatsVO vo = new DailyStatsVO();
        vo.setDate(date);
        vo.setTodayStats(today);
        vo.setCurrentStreak(checkinStatService.currentStreak(userId, date));

        List<DailyDayStatVO> history = new ArrayList<>();
        for (int i = HISTORY_DAYS - 1; i >= 0; i--) {
            LocalDate d = date.minusDays(i);
            history.add(d.equals(date) ? today : checkinStatService.storedDayStat(userId, d));
        }
        vo.setHistory(history);
        return vo;
    }

    // -------------------------------------------------------------------- 归属校验
    private DailyTask getOwned(Long userId, Long id) {
        DailyTask task = dailyTaskMapper.selectById(id);
        if (task == null || !task.getUserId().equals(userId)) {
            throw new BizException(1006, "任务不存在或无权限");
        }
        return task;
    }

    // -------------------------------------------------------------------- DailyTask → VO（含 segments）
    private DailyTaskVO toVO(DailyTask task) {
        DailyTaskVO vo = new DailyTaskVO();
        vo.setId(task.getId());
        vo.setTaskDate(task.getTaskDate());
        vo.setTitle(task.getTitle());
        vo.setSource(task.getSource());
        vo.setPlanTaskId(task.getPlanTaskId());
        vo.setEstMinutes(task.getEstMinutes());
        vo.setPriority(task.getPriority());
        vo.setStatus(task.getStatus());
        vo.setCompletedAt(task.getCompletedAt());
        vo.setSortOrder(task.getSortOrder());
        vo.setSegments(loadSegments(task.getId()).stream().map(this::toSegmentVO).toList());
        return vo;
    }

    // -------------------------------------------------------------------- 分段辅助
    /** 是否已拆分（存在至少一个分段行） */
    private boolean hasSegments(Long taskId) {
        return segmentMapper.selectCount(
                Wrappers.<DailyTaskSegment>query()
                        .eq("task_id", taskId)) > 0;
    }

    /** 按 seq 升序加载某任务的分段；空返回空列表。 */
    private List<DailyTaskSegment> loadSegments(Long taskId) {
        return segmentMapper.selectList(
                Wrappers.<DailyTaskSegment>query()
                        .eq("task_id", taskId)
                        .orderByAsc("seq"));
    }

    /** 单条分段 → VO */
    private DailyTaskSegmentVO toSegmentVO(DailyTaskSegment seg) {
        DailyTaskSegmentVO vo = new DailyTaskSegmentVO();
        vo.setId(seg.getId());
        vo.setSeq(seg.getSeq());
        vo.setEstMinutes(seg.getEstMinutes());
        vo.setStatus(seg.getStatus());
        vo.setCompletedAt(seg.getCompletedAt());
        return vo;
    }

    /**
     * 批量回填 segments：一次 IN 查询，按 taskId 分组。
     * 禁止在循环中逐条 selectById（N+1）。
     */
    private void fillSegments(List<DailyTaskVO> list) {
        if (list == null || list.isEmpty()) {
            return;
        }
        List<Long> taskIds = list.stream().map(DailyTaskVO::getId).toList();
        List<DailyTaskSegment> all = segmentMapper.selectList(
                Wrappers.<DailyTaskSegment>query()
                        .in("task_id", taskIds)
                        .orderByAsc("task_id").orderByAsc("seq"));
        Map<Long, List<DailyTaskSegment>> byTaskId = all.stream()
                .collect(Collectors.groupingBy(s -> s.getTaskId()));
        for (DailyTaskVO vo : list) {
            List<DailyTaskSegment> segs = byTaskId.getOrDefault(vo.getId(), Collections.emptyList());
            vo.setSegments(segs.stream().map(this::toSegmentVO).toList());
        }
    }

    /**
     * 按 I4 由分段重新推导主任务状态。
     * 全部分段 DONE → 主任务 DONE，completedAt 取分段最晚（空则 now）；
     * 否则 → 主任务 TODO，completedAt 置空。
     * 直接 updateActiveStatus，task 对象不会被自动同步。
     */
    private void syncParentStatus(DailyTask task) {
        List<DailyTaskSegment> segs = loadSegments(task.getId());
        if (segs.isEmpty()) {
            return; // 没分段就不动（调用方已校验）
        }
        boolean allDone = segs.stream().allMatch(s -> DailyTaskSegment.STATUS_DONE.equals(s.getStatus()));
        LocalDateTime completedAt = allDone
                ? segs.stream()
                        .map(DailyTaskSegment::getCompletedAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(LocalDateTime.now())
                : null;
        String newStatus = allDone ? DailyTask.STATUS_DONE : DailyTask.STATUS_TODO;
        dailyTaskMapper.updateActiveStatus(task.getId(), task.getUserId(), newStatus, completedAt);
    }

    /**
     * 拆分/调整拆分通用校验（I2、I3）。
     * - PLAN → 1008
     * - estMinutes < 20 → 1013
     * - 段数 < 2 或 > 10 → 1013
     * - 某段 < 10 → 1013
     * - 合计 ≠ estMinutes → 1013
     */
    private void validateSplitMinutes(DailyTask task, List<Integer> splitMinutes) {
        if (DailyTask.SOURCE_PLAN.equals(task.getSource())) {
            throw new BizException(1008, "计划任务暂不支持拆分，请使用顺延或缩短");
        }
        int total = splitMinutes.stream().mapToInt(m -> m).sum();
        if (splitMinutes.size() < 2) {
            throw new BizException(1013, "拆分至少需要 2 段");
        }
        if (splitMinutes.size() > 10) {
            throw new BizException(1013, "最多拆成 10 段");
        }
        for (Integer m : splitMinutes) {
            if (m == null || m < 10) {
                throw new BizException(1013, "每段时长至少 10 分钟");
            }
        }
        if (task.getEstMinutes() < 20) {
            throw new BizException(1013, "任务时长不足 20 分钟，不可拆分");
        }
        if (total != task.getEstMinutes()) {
            throw new BizException(1013,
                    "分段合计(" + total + "分钟)与原任务时长(" + task.getEstMinutes() + "分钟)不一致");
        }
    }
}
