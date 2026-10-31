package com.timeplanner.plan.dispatch;

import com.timeplanner.entity.DailyTask;
import com.timeplanner.service.DailyTaskDispatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * 00:30 每日清单补发（模块 E，替换 NoOp 成为注入到 DailyTaskDispatchJob 的实现）
 *
 * 定位是「幂等补齐当日投影」，不做滚动续排：
 *  - 只扫今天已排期（dispensed_date = today）但 daily_task 缺失的计划任务；
 *  - PAUSED / COMPLETED 计划跳过；
 *  - 历史日期漏发不追补，避免用户打开旧日期时突然多出一堆任务；
 *  - 单条失败记日志继续，不中断整批。
 *
 * 与 NoOpDailyTaskDispatchService 同时存在：本类标 @Primary，保证定时任务注入真实实现。
 */
@Service
@Primary
public class PlanDispatchServiceImpl implements DailyTaskDispatchService {

    private static final Logger log = LoggerFactory.getLogger(PlanDispatchServiceImpl.class);

    private final DailyTaskUpsertMapper dailyTaskUpsertMapper;

    public PlanDispatchServiceImpl(DailyTaskUpsertMapper dailyTaskUpsertMapper) {
        this.dailyTaskUpsertMapper = dailyTaskUpsertMapper;
    }

    @Override
    public int dispatch(LocalDate date) {
        List<DailyTask> missing = dailyTaskUpsertMapper.selectMissingProjections(date);
        int inserted = 0;
        for (DailyTask task : missing) {
            try {
                task.setSource(DailyTask.SOURCE_PLAN);
                task.setStatus(DailyTask.STATUS_TODO);
                if (task.getSortOrder() == null) {
                    task.setSortOrder(0);
                }
                inserted += dailyTaskUpsertMapper.upsertPlanTask(task);
            } catch (Exception e) {
                log.error("[Dispatch] 00:30 补发失败：planTaskId={} date={}", task.getPlanTaskId(), date, e);
            }
        }
        log.info("[Dispatch] 00:30 补发完成：date={}，缺发 {} 条，实际补入 {} 条",
                date, missing.size(), inserted);
        return inserted;
    }
}
