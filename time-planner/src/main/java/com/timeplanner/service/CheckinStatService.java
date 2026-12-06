package com.timeplanner.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.dto.DailyDayStatVO;
import com.timeplanner.entity.CheckinStat;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.mapper.CheckinStatMapper;
import com.timeplanner.mapper.DailyTaskMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 打卡统计服务
 *
 * 口径（已与需求确认）：
 *  1. 完成率 = DONE 数 / 当天任务总数（SKIPPED 计入分母、不计入分子）
 *  2. 成功 = 全部完成 或 完成率 ≥ 80%
 *  3. 无任务日不产生统计行，连续天数不中断也不增加
 *  4. 连续天数结算：当天成功 → 上一有效日 streak + 1；否则 0
 */
@Service
public class CheckinStatService {

    /** 成功判定阈值（写死配置，与交接文档验收标准一致） */
    private static final BigDecimal SUCCESS_RATE = new BigDecimal("80");

    private final CheckinStatMapper checkinStatMapper;
    private final DailyTaskMapper dailyTaskMapper;
    private final Clock clock;

    @Autowired
    public CheckinStatService(CheckinStatMapper checkinStatMapper, DailyTaskMapper dailyTaskMapper) {
        this(checkinStatMapper, dailyTaskMapper, Clock.systemDefaultZone());
    }

    /** 测试注入固定 Clock：recalcRange / currentStreak 的"今天"不再取真实墙钟 */
    public CheckinStatService(CheckinStatMapper checkinStatMapper, DailyTaskMapper dailyTaskMapper, Clock clock) {
        this.checkinStatMapper = checkinStatMapper;
        this.dailyTaskMapper = dailyTaskMapper;
        this.clock = clock;
    }

    /**
     * 重算 [fromDate, today] 的每日快照（必须在任务变更的同一事务内调用）
     * 无任务日删除已有统计行，并继续向后重算
     */
    @Transactional(rollbackFor = Exception.class)
    public void recalcRange(Long userId, LocalDate fromDate) {
        LocalDate today = LocalDate.now(clock);
        LocalDate cursor = fromDate;
        if (cursor.isAfter(today)) {
            return;
        }
        int prevStreak = previousStreak(userId, cursor);

        while (!cursor.isAfter(today)) {
            DailyDayStatVO day = computeDayStat(userId, cursor);
            if (day.getTotal() == 0) {
                checkinStatMapper.delete(new QueryWrapper<CheckinStat>()
                        .eq("user_id", userId).eq("stat_date", cursor));
            } else {
                int streak = day.getSuccess() ? prevStreak + 1 : 0;
                upsert(userId, cursor, day, streak);
                prevStreak = streak;
            }
            cursor = cursor.plusDays(1);
        }
    }

    /** 实时计算某日快照（不落库，保证页面看到的是最新状态） */
    public DailyDayStatVO computeDayStat(Long userId, LocalDate date) {
        List<DailyTask> tasks = dailyTaskMapper.selectList(new QueryWrapper<DailyTask>()
                .eq("user_id", userId).eq("task_date", date));
        int total = tasks.size();
        int done = (int) tasks.stream().filter(t -> DailyTask.STATUS_DONE.equals(t.getStatus())).count();
        int skipped = (int) tasks.stream().filter(t -> DailyTask.STATUS_SKIPPED.equals(t.getStatus())).count();

        DailyDayStatVO vo = new DailyDayStatVO();
        vo.setDate(date);
        vo.setTotal(total);
        vo.setDone(done);
        vo.setSkipped(skipped);
        BigDecimal rate = total == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(done).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
        vo.setCompletionRate(rate);
        vo.setSuccess(total > 0 && (done == total || rate.compareTo(SUCCESS_RATE) >= 0));
        return vo;
    }

    /**
     * 展示用连续天数：今天已达标则含今天，否则取截至昨天（无任务日自动跳过）
     * 查询未来日期时按今天计算，未来日期不参与连续天数
     */
    public int currentStreak(Long userId, LocalDate date) {
        LocalDate effective = date.isAfter(LocalDate.now(clock)) ? LocalDate.now(clock) : date;
        DailyDayStatVO today = computeDayStat(userId, effective);
        int prev = previousStreak(userId, effective);
        return today.getSuccess() ? prev + 1 : prev;
    }

    /** 读取已落库的某日快照；没有则返回全零快照 */
    public DailyDayStatVO storedDayStat(Long userId, LocalDate date) {
        CheckinStat row = checkinStatMapper.selectOne(new QueryWrapper<CheckinStat>()
                .eq("user_id", userId).eq("stat_date", date));
        if (row == null) {
            return zeroStat(date);
        }
        DailyDayStatVO vo = new DailyDayStatVO();
        vo.setDate(date);
        vo.setTotal(row.getTotalCount());
        vo.setDone(row.getDoneCount());
        vo.setSkipped(row.getSkippedCount());
        vo.setCompletionRate(row.getCompletionRate());
        vo.setSuccess(row.getSuccess() != null && row.getSuccess() == 1);
        return vo;
    }

    /** 上一有效日（有任务且有统计行）的结算 streak；没有则 0 */
    private int previousStreak(Long userId, LocalDate date) {
        CheckinStat row = checkinStatMapper.selectOne(new QueryWrapper<CheckinStat>()
                .eq("user_id", userId)
                .lt("stat_date", date)
                .gt("total_count", 0)
                .orderByDesc("stat_date")
                .last("LIMIT 1"));
        return row == null || row.getStreak() == null ? 0 : row.getStreak();
    }

    private void upsert(Long userId, LocalDate date, DailyDayStatVO day, int streak) {
        CheckinStat row = checkinStatMapper.selectOne(new QueryWrapper<CheckinStat>()
                .eq("user_id", userId).eq("stat_date", date));
        boolean exists = row != null;
        if (!exists) {
            row = new CheckinStat();
            row.setUserId(userId);
            row.setStatDate(date);
        }
        row.setTotalCount(day.getTotal());
        row.setDoneCount(day.getDone());
        row.setSkippedCount(day.getSkipped());
        row.setCompletionRate(day.getCompletionRate());
        row.setSuccess(day.getSuccess() ? 1 : 0);
        row.setStreak(streak);
        if (exists) {
            checkinStatMapper.updateById(row);
        } else {
            checkinStatMapper.insert(row);
        }
    }

    private DailyDayStatVO zeroStat(LocalDate date) {
        DailyDayStatVO vo = new DailyDayStatVO();
        vo.setDate(date);
        vo.setTotal(0);
        vo.setDone(0);
        vo.setSkipped(0);
        vo.setCompletionRate(BigDecimal.ZERO);
        vo.setSuccess(false);
        return vo;
    }
}
