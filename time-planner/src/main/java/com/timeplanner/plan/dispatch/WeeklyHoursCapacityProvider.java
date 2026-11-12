package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.entity.StudyPlan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * 基于计划声明的每周可投入时间计算日容量（模块 E 本期唯一实现）
 *
 * 容量计算规则（向下取整，避免装填总量超出真实容量）：
 * - weekendHours == null：兼容存量计划，周中/周末统一 = weeklyHours × 60 / 7
 * - weekendHours == 0：周末不学习，周中 = weeklyHours × 60 / 5，周末 = 0
 * - weekendHours > 0：
 *     周中 = (weeklyHours - weekendHours) × 60 / 5
 *     周末 = weekendHours × 60 / 2
 * 每日容量再与 dailyCapMinutes 取 min 封顶。
 *
 * 注意：封顶后每周总容量可能小于 weeklyHours×60，可行性检查必须使用封顶后的实际容量求和。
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
        BigDecimal weeklyHours = plan.getWeeklyHours();
        BigDecimal weekendHours = plan.getWeekendHours();
        boolean isWeekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;

        int cap;
        if (weekendHours == null) {
            // 存量兼容：7 日均摊
            cap = weeklyHours.multiply(BigDecimal.valueOf(60))
                    .divide(BigDecimal.valueOf(7), 0, RoundingMode.FLOOR)
                    .intValue();
        } else if (weekendHours.compareTo(BigDecimal.ZERO) == 0) {
            // 周末不学习
            cap = isWeekend ? 0 : weeklyHours.multiply(BigDecimal.valueOf(60))
                    .divide(BigDecimal.valueOf(5), 0, RoundingMode.FLOOR)
                    .intValue();
        } else {
            // 周末/周中拆分
            if (isWeekend) {
                cap = weekendHours.multiply(BigDecimal.valueOf(60))
                        .divide(BigDecimal.valueOf(2), 0, RoundingMode.FLOOR)
                        .intValue();
            } else {
                cap = weeklyHours.subtract(weekendHours).multiply(BigDecimal.valueOf(60))
                        .divide(BigDecimal.valueOf(5), 0, RoundingMode.FLOOR)
                        .intValue();
            }
        }
        return Math.min(cap, dailyCapMinutes);
    }
}
