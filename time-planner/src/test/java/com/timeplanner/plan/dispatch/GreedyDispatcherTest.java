package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.dispatch.GreedyDispatcher.Candidate;
import com.timeplanner.plan.dispatch.GreedyDispatcher.Outcome;
import com.timeplanner.plan.entity.PlanTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GreedyDispatcher 单元测试（T1~T9，离线无数据库）
 * 覆盖两轮装填、空日独占、独占上限、告警与 cursor 单调性
 */
class GreedyDispatcherTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);

    private final GreedyDispatcher dispatcher = new GreedyDispatcher(3, 300);

    @Test
    @DisplayName("T1 空任务列表：返回空结果且不抛异常")
    void emptyCandidates() {
        Outcome outcome = run(List.of(), 300, FROM);

        assertThat(outcome.placements()).isEmpty();
        assertThat(outcome.delayed()).isEmpty();
        assertThat(outcome.soloCount()).isZero();
        assertThat(outcome.capacityWarning()).isNull();
    }

    @Test
    @DisplayName("T2 全部装得下：每条都有日期，无 DELAYED")
    void allFit() {
        List<Candidate> tasks = List.of(
                candidate(1, 60, 1, 1),
                candidate(2, 60, 1, 1),
                candidate(3, 60, 1, 1));

        Outcome outcome = run(tasks, 300, FROM.plusDays(10));

        assertThat(outcome.delayed()).isEmpty();
        assertThat(outcome.placements()).hasSize(3);
        assertThat(outcome.placements()).allSatisfy(p -> assertThat(p.date()).isNotNull());
    }

    @Test
    @DisplayName("T3 严重超载：低优先级先延期，核心任务尽量保留")
    void severeOverloadDelaysLowPriorityFirst() {
        List<Candidate> tasks = List.of(
                candidate(1, 20, 1, 1),
                candidate(2, 20, 1, 1),
                candidate(3, 30, 3, 1),
                candidate(4, 30, 3, 1),
                candidate(5, 30, 3, 1));

        Outcome outcome = run(tasks, 60, FROM);

        assertThat(outcome.delayed()).hasSize(3);
        assertThat(outcome.delayed()).allSatisfy(t ->
                assertThat(t.getPriority()).isEqualTo(PlanTask.PRIORITY_OPTIONAL));
        assertThat(outcome.placements()).hasSize(2);
        assertThat(outcome.placements()).allSatisfy(p ->
                assertThat(p.task().getPriority()).isEqualTo(PlanTask.PRIORITY_CORE));
    }

    @Test
    @DisplayName("T4 单任务超过日容量硬顶：延期且不独占，其他任务正常装填")
    void taskLargerThanCapIsDelayed() {
        List<Candidate> tasks = List.of(
                candidate(1, 360, 1, 1),
                candidate(2, 60, 2, 1));

        Outcome outcome = run(tasks, 300, FROM);

        assertThat(outcome.delayed()).hasSize(1);
        assertThat(outcome.delayed().get(0).getId()).isEqualTo(1L);
        assertThat(outcome.placements()).hasSize(1);
        assertThat(outcome.placements().get(0).task().getId()).isEqualTo(2L);
        assertThat(outcome.soloCount()).isZero();
    }

    @Test
    @DisplayName("T5 两轮装填：第一轮超预算的任务在第二轮用满容量时装上")
    void secondRoundUsesFullCapacity() {
        List<Candidate> tasks = List.of(
                candidate(1, 60, 1, 1),
                candidate(2, 30, 1, 1));

        Outcome outcome = run(tasks, 100, FROM);

        assertThat(outcome.delayed()).isEmpty();
        assertThat(outcome.placements()).hasSize(2);
        assertThat(outcome.placements()).allSatisfy(p -> assertThat(p.date()).isEqualTo(FROM));
    }

    @Test
    @DisplayName("T6 cursor 不回退：第二阶段任务日期不早于第一阶段最后日期")
    void cursorNeverRegresses() {
        List<Candidate> tasks = List.of(
                candidate(1, 150, 1, 1),
                candidate(2, 150, 1, 1),
                candidate(3, 60, 1, 2));

        Outcome outcome = run(tasks, 300, FROM.plusDays(5));

        LocalDate lastOfPhase1 = outcome.placements().stream()
                .filter(p -> p.phaseSeq() == 1)
                .map(GreedyDispatcher.Placement::date)
                .max(LocalDate::compareTo)
                .orElseThrow();
        LocalDate phase2Date = outcome.placements().stream()
                .filter(p -> p.phaseSeq() == 2)
                .map(GreedyDispatcher.Placement::date)
                .findFirst()
                .orElseThrow();

        assertThat(phase2Date).isAfterOrEqualTo(lastOfPhase1);
        assertThat(phase2Date).isEqualTo(FROM.plusDays(1));
    }

    @Test
    @DisplayName("T7 空日独占：容量低于单任务时长时靠独占排入并触发告警")
    void soloFillsEmptyDay() {
        List<Candidate> tasks = List.of(candidate(1, 30, 1, 1));

        Outcome outcome = run(tasks, 25, FROM.plusDays(10));

        assertThat(outcome.placements()).hasSize(1);
        assertThat(outcome.placements().get(0).solo()).isTrue();
        assertThat(outcome.placements().get(0).date()).isEqualTo(FROM);
        assertThat(outcome.soloCount()).isEqualTo(1);
        assertThat(outcome.capacityWarning()).isNotNull().contains("每日容量");
    }

    @Test
    @DisplayName("T8 独占次数上限：10 个任务只有 ceil(10×0.2)=2 个独占，其余延期")
    void soloCountIsLimited() {
        List<Candidate> tasks = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            tasks.add(candidate(i, 30, 1, 1));
        }

        Outcome outcome = run(tasks, 25, FROM.plusDays(10));

        assertThat(outcome.soloLimit()).isEqualTo(2);
        assertThat(outcome.soloCount()).isEqualTo(2);
        assertThat(outcome.placements()).hasSize(2);
        assertThat(outcome.delayed()).hasSize(8);
        assertThat(outcome.placements()).allSatisfy(p -> assertThat(p.solo()).isTrue());
    }

    @Test
    @DisplayName("T9 独占触发告警：soloCount>0 时告警包含每日容量说明")
    void soloTriggersCapacityWarning() {
        List<Candidate> tasks = List.of(
                candidate(1, 30, 1, 1),
                candidate(2, 30, 1, 1));

        Outcome outcome = run(tasks, 25, FROM.plusDays(10));

        assertThat(outcome.soloCount()).isPositive();
        assertThat(outcome.capacityWarning()).isNotNull().contains("每日容量");
    }

    // ---------- 内部辅助 ----------

    private Outcome run(List<Candidate> tasks, int cap, LocalDate deadline) {
        Function<LocalDate, Integer> capFn = d -> cap;
        Function<LocalDate, Integer> budgetFn = d -> Math.max(1, (int) Math.floor(cap * 0.8));
        return dispatcher.dispatch(tasks, capFn, budgetFn, FROM, deadline);
    }

    private Candidate candidate(long id, int est, int priority, int phaseSeq) {
        PlanTask task = new PlanTask();
        task.setId(id);
        task.setTitle("任务" + id);
        task.setSubject("科目" + (id % 2));
        task.setEstMinutes(est);
        task.setPriority(priority);
        task.setIsReview(0);
        task.setStatus(PlanTask.STATUS_PENDING);
        return new Candidate(task, phaseSeq);
    }
}
