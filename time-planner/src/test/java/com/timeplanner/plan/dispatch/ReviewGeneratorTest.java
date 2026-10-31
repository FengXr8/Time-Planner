package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.entity.PlanTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 复习任务生成单测（V8b / 顺延 / T12 超截止）
 */
class ReviewGeneratorTest {

    private final LocalDate sourceDate = LocalDate.of(2026, 11, 1);

    @Test
    @DisplayName("V8b 截止日仅剩 20 天：只生成 d+1 / d+3 两轮")
    void onlyTwoRoundsWhenDeadlineNear() {
        ReviewGenerator generator = new ReviewGenerator(2, 1.2);
        LocalDate deadline = sourceDate.plusDays(20);

        List<ReviewGenerator.ReviewTask> reviews = generator.generate(
                List.of(placement(200)), Map.of(), deadline, d -> 300);

        assertThat(reviews).hasSize(2);
        assertThat(reviews.get(0).round()).isEqualTo(1);
        assertThat(reviews.get(0).date()).isEqualTo(sourceDate.plusDays(1));
        assertThat(reviews.get(1).round()).isEqualTo(2);
        assertThat(reviews.get(1).date()).isEqualTo(sourceDate.plusDays(3));
        assertThat(reviews).allSatisfy(r -> assertThat(r.estMinutes()).isEqualTo(30));
    }

    @Test
    @DisplayName("SRC=60 时复习时长 max(30,⌊60×25%⌋)=15，间隔按剩余 30 天取 [1,3,7]")
    void threeRoundsForThirtyDaysLeft() {
        ReviewGenerator generator = new ReviewGenerator(2, 1.2);
        LocalDate deadline = sourceDate.plusDays(30);

        List<ReviewGenerator.ReviewTask> reviews = generator.generate(
                List.of(placement(60)), Map.of(), deadline, d -> 300);

        assertThat(reviews).hasSize(3);
        assertThat(reviews).allSatisfy(r -> assertThat(r.estMinutes()).isEqualTo(15));
    }

    @Test
    @DisplayName("当天已满：复习顺延，最多 shift-max-days 天")
    void shiftsWhenDayIsFull() {
        ReviewGenerator generator = new ReviewGenerator(2, 1.2);
        Map<LocalDate, Integer> used = new HashMap<>();
        used.put(sourceDate.plusDays(1), 100);

        List<ReviewGenerator.ReviewTask> reviews = generator.generate(
                List.of(placement(120)), used, sourceDate.plusDays(30), d -> 100);

        // cap=100，cap×1.2=120，100+30=130 超限 → 顺延 1 天到 d+2（次日为空，不再顺延）
        assertThat(reviews.get(0).date()).isEqualTo(sourceDate.plusDays(2));
    }

    @Test
    @DisplayName("T12 顺延后越过截止日：该轮及后续轮次不生成")
    void roundSkippedWhenShiftExceedsDeadline() {
        ReviewGenerator generator = new ReviewGenerator(25, 1.2);

        List<ReviewGenerator.ReviewTask> reviews = generator.generate(
                List.of(placement(120)), Map.of(), sourceDate.plusDays(30), d -> 1);

        assertThat(reviews).extracting(ReviewGenerator.ReviewTask::round)
                .containsExactly(1, 2);
    }

    @Test
    @DisplayName("源时长过小（⌊est×25%⌋=0）时不生成复习任务")
    void zeroLengthReviewSkipped() {
        ReviewGenerator generator = new ReviewGenerator(2, 1.2);

        List<ReviewGenerator.ReviewTask> reviews = generator.generate(
                List.of(placement(3)), Map.of(), sourceDate.plusDays(30), d -> 300);

        assertThat(reviews).isEmpty();
    }

    private GreedyDispatcher.Placement placement(int estMinutes) {
        PlanTask task = new PlanTask();
        task.setId(1L);
        task.setPlanId(1L);
        task.setVersion(1);
        task.setTitle("源任务");
        task.setSubject("数学");
        task.setEstMinutes(estMinutes);
        task.setPriority(PlanTask.PRIORITY_IMPORTANT);
        task.setIsReview(0);
        task.setStatus(PlanTask.STATUS_DISPENSED);
        task.setDispensedDate(sourceDate);
        return new GreedyDispatcher.Placement(task, 1, sourceDate, false);
    }
}
