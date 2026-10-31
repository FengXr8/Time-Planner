package com.timeplanner.plan.dispatch;

import com.timeplanner.common.BizException;
import com.timeplanner.plan.entity.StudyPlan;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * 计划状态机（模块 E，表驱动）
 *
 * GENERATING → DRAFT/FAILED 由 PlanGenerateService 直接写库，不经过本状态机；
 * 用户触发的流转只有以下 5 条，其余一律 1009。
 */
@Component
public class PlanStateMachine {

    private static final Map<String, Set<String>> ALLOWED = Map.of(
            StudyPlan.STATUS_DRAFT, Set.of(StudyPlan.STATUS_CONFIRMED),
            StudyPlan.STATUS_CONFIRMED, Set.of(StudyPlan.STATUS_PAUSED, StudyPlan.STATUS_COMPLETED),
            StudyPlan.STATUS_PAUSED, Set.of(StudyPlan.STATUS_CONFIRMED, StudyPlan.STATUS_COMPLETED)
    );

    public boolean canTransit(String from, String to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /** 非法流转抛 1009 */
    public void assertCanTransit(String from, String to) {
        if (!canTransit(from, to)) {
            throw new BizException(1009, "当前状态不支持该操作");
        }
    }
}
