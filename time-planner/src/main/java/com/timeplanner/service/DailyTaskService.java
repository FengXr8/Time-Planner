package com.timeplanner.service;

import com.timeplanner.common.BizException;
import com.timeplanner.dto.DailyCalendarVO;
import com.timeplanner.dto.DailyDayStatVO;
import com.timeplanner.dto.DailyStatsVO;
import com.timeplanner.dto.DailyTaskRequest;
import com.timeplanner.dto.DailyTaskVO;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.mapper.DailyTaskMapper;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 每日清单服务（模块 C）
 *
 * 一致性红线：
 *  - daily_task 是计划任务的“日投影”，PLAN 任务只允许状态变更，内容由计划模块维护
 *  - 任何任务变更与 checkin_stat 重算必须在同一事务内完成
 */
@Service
public class DailyTaskService {

    private static final int HISTORY_DAYS = 7;

    private final DailyTaskMapper dailyTaskMapper;
    private final CheckinStatService checkinStatService;
    private final PlanTaskMapper planTaskMapper;

    public DailyTaskService(DailyTaskMapper dailyTaskMapper, CheckinStatService checkinStatService,
                            PlanTaskMapper planTaskMapper) {
        this.dailyTaskMapper = dailyTaskMapper;
        this.checkinStatService = checkinStatService;
        this.planTaskMapper = planTaskMapper;
    }

    /** 按日期查询（手工在前按排序号，计划任务同样按排序号）；join 带出来源计划信息供卡片副标题显示 */
    public List<DailyTaskVO> list(Long userId, LocalDate date) {
        return dailyTaskMapper.listByDate(userId, date);
    }

    /** 打卡月历：当月任务明细，月历网格与逐行视图由前端从同一份数据派生 */
    public DailyCalendarVO calendar(Long userId, String month) {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            throw new BizException(1009, "月份参数不合法，格式应为 yyyy-MM");
        }
        YearMonth ym;
        try {
            ym = YearMonth.parse(month);
        } catch (Exception e) {
            throw new BizException(1009, "月份参数不合法，格式应为 yyyy-MM");
        }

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

    /** 新增手工任务 */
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

    /** 修改内容：仅 MANUAL 任务允许；PLAN 任务只允许状态变更 */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO update(Long userId, Long id, DailyTaskRequest req) {
        DailyTask task = getOwned(userId, id);
        if (DailyTask.SOURCE_PLAN.equals(task.getSource())) {
            throw new BizException(1008, "计划任务内容由学习计划模块维护，每日清单仅支持状态变更");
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

    /**
     * 顺延任务到指定日期。
     * MANUAL：仅改 daily_task.taskDate；
     * PLAN：同步更新 plan_task.dispensedDate，保持投影与计划树一致。
     */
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

    /**
     * 拆分任务：仅 MANUAL 任务允许。
     * splitMinutes 各段之和应等于原时长（不强制，按用户输入为准）；
     * 原任务时长取第一段，其余段新建为同日期的手工任务，标题追加"(第N部分)"。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<DailyTaskVO> split(Long userId, Long id, List<Integer> splitMinutes) {
        if (splitMinutes == null || splitMinutes.size() < 2) {
            throw new BizException(1013, "拆分至少需要 2 段");
        }
        for (Integer m : splitMinutes) {
            if (m == null || m < 10) {
                throw new BizException(1013, "每段时长至少 10 分钟");
            }
        }
        DailyTask task = getOwned(userId, id);
        if (DailyTask.SOURCE_PLAN.equals(task.getSource())) {
            throw new BizException(1008, "计划任务暂不支持拆分，请使用顺延或缩短");
        }
        // 原任务缩为第一段
        task.setEstMinutes(splitMinutes.get(0));
        dailyTaskMapper.updateById(task);

        List<DailyTaskVO> result = new ArrayList<>();
        result.add(toVO(task));
        // 其余段新建
        for (int i = 1; i < splitMinutes.size(); i++) {
            DailyTask part = new DailyTask();
            part.setUserId(userId);
            part.setTaskDate(task.getTaskDate());
            part.setTitle(task.getTitle() + "（第" + (i + 1) + "部分）");
            part.setSource(DailyTask.SOURCE_MANUAL);
            part.setEstMinutes(splitMinutes.get(i));
            part.setPriority(task.getPriority());
            part.setStatus(DailyTask.STATUS_TODO);
            part.setSortOrder(task.getSortOrder() + i);
            dailyTaskMapper.insert(part);
            result.add(toVO(part));
        }
        checkinStatService.recalcRange(userId, task.getTaskDate());
        return result;
    }

    /**
     * 缩短任务预估时长。
     * MANUAL：仅改 daily_task.estMinutes；
     * PLAN：同步更新 plan_task.estMinutes，保持一致。
     */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO shorten(Long userId, Long id, Integer newMinutes) {
        if (newMinutes == null || newMinutes < 10) {
            throw new BizException(1013, "缩短后时长至少 10 分钟");
        }
        DailyTask task = getOwned(userId, id);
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

    /** 删除：仅 MANUAL 任务允许 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long id) {
        DailyTask task = getOwned(userId, id);
        if (DailyTask.SOURCE_PLAN.equals(task.getSource())) {
            throw new BizException(1008, "计划任务由学习计划模块维护，每日清单不支持删除");
        }
        dailyTaskMapper.deleteById(id);
        checkinStatService.recalcRange(userId, task.getTaskDate());
    }

    /** 状态变更（打卡 / 撤销 / 跳过）：TODO、DONE、SKIPPED 之间的切换 */
    @Transactional(rollbackFor = Exception.class)
    public DailyTaskVO changeStatus(Long userId, Long id, String status) {
        if (!DailyTask.STATUS_TODO.equals(status)
                && !DailyTask.STATUS_DONE.equals(status)
                && !DailyTask.STATUS_SKIPPED.equals(status)) {
            throw new BizException(1009, "状态不合法，仅支持 TODO / DONE / SKIPPED");
        }
        DailyTask task = getOwned(userId, id);
        task.setStatus(status);
        task.setCompletedAt(DailyTask.STATUS_DONE.equals(status) ? LocalDateTime.now() : null);
        if (dailyTaskMapper.updateActiveStatus(id, userId, task.getStatus(), task.getCompletedAt()) != 1) {
            throw new BizException(1009, "每日任务已变化，请刷新后重试");
        }

        // 打卡回流（模块 E）：计划任务的状态同步回 plan_task，完成率统计才有数据源
        // 仅活动投影可回写：旧版本归档后其每日投影仍可能可点，禁止把 ARCHIVED 改回活动状态
        if (DailyTask.SOURCE_PLAN.equals(task.getSource()) && task.getPlanTaskId() != null) {
            PlanTask planTask = planTaskMapper.selectById(task.getPlanTaskId());
            if (planTask != null && (PlanTask.STATUS_DISPENSED.equals(planTask.getStatus())
                    || PlanTask.STATUS_DONE.equals(planTask.getStatus()))) {
                planTaskMapper.updateStatusByDailyTask(task.getPlanTaskId(),
                        DailyTask.STATUS_DONE.equals(status) ? PlanTask.STATUS_DONE : PlanTask.STATUS_DISPENSED);
            }
        }

        checkinStatService.recalcRange(userId, task.getTaskDate());
        return toVO(task);
    }

    /** 当日快照 + 当前连续天数 + 近 7 天历史 */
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

    /** 归属校验：不是自己的任务一律拒绝 */
    private DailyTask getOwned(Long userId, Long id) {
        DailyTask task = dailyTaskMapper.selectById(id);
        if (task == null || !task.getUserId().equals(userId)) {
            throw new BizException(1006, "任务不存在或无权限");
        }
        return task;
    }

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
        return vo;
    }
}
