package com.timeplanner.service;

import java.time.LocalDate;

/**
 * 每日清单生成扩展点（可拔插）
 * 模块 C 只预留调度骨架；真正的“计划任务按日下发”由模块 E 实现并替换 NoOp。
 */
public interface DailyTaskDispatchService {

    /**
     * 为指定日期生成/补齐当日清单
     * @return 本次实际下发的任务数
     */
    int dispatch(LocalDate date);
}
