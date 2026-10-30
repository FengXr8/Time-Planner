package com.timeplanner.job;

import com.timeplanner.service.DailyTaskDispatchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 每日清单定时生成骨架：每天 00:30（Asia/Shanghai）触发生成器
 * 具体下发逻辑在 DailyTaskDispatchService，当前为 NoOp（模块 E 接入后替换）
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
