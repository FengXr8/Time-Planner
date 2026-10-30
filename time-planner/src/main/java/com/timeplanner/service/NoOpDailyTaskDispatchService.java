package com.timeplanner.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/**
 * 每日清单生成的空实现（模块 C 调度骨架）
 *
 * 模块 D/E 未开工时没有“计划任务”可下发，本实现只留日志、返回 0。
 * 模块 E 落地真实下发后：
 *  1. 新增真实实现类（同样实现 DailyTaskDispatchService）
 *  2. 移除本类的 @Primary，或按配置条件装配
 * 注意：对外口径是“调度扩展点已预留”，实际生成在模块 E 验收，不能宣称定时生成已完成。
 */
@Slf4j
@Service
@Primary
public class NoOpDailyTaskDispatchService implements DailyTaskDispatchService {

    @Override
    public int dispatch(LocalDate date) {
        log.info("[模块C调度骨架] {} 暂无可下发的计划任务（NoOp），下发数=0", date);
        return 0;
    }
}
