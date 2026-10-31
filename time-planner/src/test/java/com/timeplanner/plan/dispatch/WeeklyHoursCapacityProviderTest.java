package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.entity.StudyPlan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WeeklyHoursCapacityProvider 单元测试（T17/T18）
 */
class WeeklyHoursCapacityProviderTest {

    private final WeeklyHoursCapacityProvider provider = new WeeklyHoursCapacityProvider(300);

    @Test
    @DisplayName("T17 容量取 min：10h/周 ≈ 85 分钟/天，低于硬顶 300")
    void capTakesMinWithHardCap() {
        StudyPlan plan = planWithHours("10");

        int cap = provider.capOf(1L, plan, LocalDate.now());

        assertThat(cap).isEqualTo(85);
    }

    @Test
    @DisplayName("T18 容量向下取整：1h/周 = 8.57 分钟 → 8，不是 9")
    void capRoundsFloor() {
        StudyPlan plan = planWithHours("1");

        int cap = provider.capOf(1L, plan, LocalDate.now());

        assertThat(cap).isEqualTo(8);
    }

    @Test
    @DisplayName("weeklyHours 为空：返回 0 交给链上下一个 Provider")
    void nullWeeklyHoursReturnsZero() {
        StudyPlan plan = new StudyPlan();

        assertThat(provider.capOf(1L, plan, LocalDate.now())).isZero();
    }

    private StudyPlan planWithHours(String hours) {
        StudyPlan plan = new StudyPlan();
        plan.setWeeklyHours(new BigDecimal(hours));
        return plan;
    }
}
