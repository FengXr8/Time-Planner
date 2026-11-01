package com.timeplanner.job;

import com.timeplanner.service.DailyTaskDispatchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 每日清单定时补发：每天 00:30（Asia/Shanghai）触发
 * 具体逻辑在 DailyTaskDispatchService：补发当天应发但清单缺失的计划任务投影，
 * PAUSED/COMPLETED 计划跳过，历史漏发不追补
 */
@Slf4j
@Component
public class DailyTaskDispatchJob {

    private final DailyTaskDispatchService dispatchService;

    public DailyTaskDispatchJob(DailyTaskDispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @Scheduled(cron = "0 30 0 * * ?", zone = "Asia/Shanghai")
    public void dispatchToday() {
        LocalDate today = LocalDate.now();
        int count = dispatchService.dispatch(today);
        log.info("[模块C] 00:30 定时生成触发完成，日期={}，下发任务数={}", today, count);
    }
}
