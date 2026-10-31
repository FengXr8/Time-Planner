package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.entity.StudyPlan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * 基于计划声明的每周可投入时间计算日容量（模块 E 本期唯一实现）
 *
 * cap = min( floor(weeklyHours × 60 / 7), daily-cap-minutes )
 * 必须向下取整：向上取整会让装填总量超出真实容量。
 */
@Component
@Order(10)
public class WeeklyHoursCapacityProvider implements CapacityProvider {

    private final int dailyCapMinutes;

    public WeeklyHoursCapacityProvider(
            @Value("${timeplanner.plan.daily-cap-minutes:300}") int dailyCapMinutes) {
        this.dailyCapMinutes = dailyCapMinutes;
    }

    @Override
    public int capOf(Long userId, StudyPlan plan, LocalDate date) {
        if (plan == null || plan.getWeeklyHours() == null) {
            return 0;
        }
        int cap = plan.getWeeklyHours()
                .multiply(BigDecimal.valueOf(60))
                .divide(BigDecimal.valueOf(7), 0, RoundingMode.FLOOR)
                .intValue();
        return Math.min(cap, dailyCapMinutes);
    }
}
