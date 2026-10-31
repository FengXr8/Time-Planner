package com.timeplanner.plan.dispatch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 复习间隔/时长纯函数单测（T10 / T11）
 */
class ReviewIntervalPolicyTest {

    @Test
    @DisplayName("T10 间隔边界：59→[1,3,7]；60→[1,3,7,15]；29→[1,3]；30→[1,3,7]")
    void gapBoundaries() {
        assertThat(ReviewIntervalPolicy.gaps(59)).containsExactly(1, 3, 7);
        assertThat(ReviewIntervalPolicy.gaps(60)).containsExactly(1, 3, 7, 15);
        assertThat(ReviewIntervalPolicy.gaps(29)).containsExactly(1, 3);
        assertThat(ReviewIntervalPolicy.gaps(30)).containsExactly(1, 3, 7);
    }

    @Test
    @DisplayName("T11 复习时长封顶：120→30；60→15；40→10；10→2")
    void reviewMinutesCapped() {
        assertThat(ReviewIntervalPolicy.reviewMinutes(120)).isEqualTo(30);
        assertThat(ReviewIntervalPolicy.reviewMinutes(60)).isEqualTo(15);
        assertThat(ReviewIntervalPolicy.reviewMinutes(40)).isEqualTo(10);
        assertThat(ReviewIntervalPolicy.reviewMinutes(10)).isEqualTo(2);
    }
}
