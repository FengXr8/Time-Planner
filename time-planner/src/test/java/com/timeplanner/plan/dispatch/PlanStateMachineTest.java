package com.timeplanner.plan.dispatch;

import com.timeplanner.common.BizException;
import com.timeplanner.plan.entity.StudyPlan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 状态机穷举（T14）：5 条合法流转通过，其余 31 种组合抛 1009
 */
class PlanStateMachineTest {

    private final PlanStateMachine stateMachine = new PlanStateMachine();

    private final List<String> states = List.of(
            StudyPlan.STATUS_GENERATING,
            StudyPlan.STATUS_DRAFT,
            StudyPlan.STATUS_CONFIRMED,
            StudyPlan.STATUS_PAUSED,
            StudyPlan.STATUS_COMPLETED,
            StudyPlan.STATUS_FAILED);

    private final Set<String> legal = Set.of(
            StudyPlan.STATUS_DRAFT + "->" + StudyPlan.STATUS_CONFIRMED,
            StudyPlan.STATUS_CONFIRMED + "->" + StudyPlan.STATUS_PAUSED,
            StudyPlan.STATUS_CONFIRMED + "->" + StudyPlan.STATUS_COMPLETED,
            StudyPlan.STATUS_PAUSED + "->" + StudyPlan.STATUS_CONFIRMED,
            StudyPlan.STATUS_PAUSED + "->" + StudyPlan.STATUS_COMPLETED);

    @Test
    @DisplayName("T14 36 种组合穷举：仅 5 条合法，其余一律 1009")
    void exhaustiveTransitions() {
        int legalCount = 0;
        for (String from : states) {
            for (String to : states) {
                if (legal.contains(from + "->" + to)) {
                    stateMachine.assertCanTransit(from, to);
                    assertThat(stateMachine.canTransit(from, to)).isTrue();
                    legalCount++;
                } else {
                    assertThat(stateMachine.canTransit(from, to)).isFalse();
                    assertThatThrownBy(() -> stateMachine.assertCanTransit(from, to))
                            .isInstanceOf(BizException.class)
                            .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));
                }
            }
        }
        assertThat(legalCount).isEqualTo(5);
    }
}
