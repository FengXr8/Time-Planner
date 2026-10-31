package com.timeplanner.plan.dispatch;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 艾宾浩斯复习任务生成（模块 E，确定性算法）
 *
 * 对本轮新下发的新知任务查间隔表，按「源任务下发日 + gap」生成复习任务；
 * 复习与当天已装填内容之和超过 cap×review-cap-ratio 时最多顺延 review-shift-max-days 天，
 * 仍越过截止日则丢弃该轮及后续轮次。
 */
@Component
public class ReviewGenerator {

    /** 一条待写入的复习任务：源装填结果 + 轮次 + 日期 + 时长 */
    public record ReviewTask(GreedyDispatcher.Placement source, int round, LocalDate date, int estMinutes) {
    }

    private final int maxShiftDays;
    private final double reviewCapRatio;

    public ReviewGenerator(
            @Value("${timeplanner.plan.dispatch.review-shift-max-days:2}") int maxShiftDays,
            @Value("${timeplanner.plan.dispatch.review-cap-ratio:1.2}") double reviewCapRatio) {
        this.maxShiftDays = maxShiftDays;
        this.reviewCapRatio = reviewCapRatio;
    }

    /**
     * @param placements 本轮新下发的新知任务
     * @param newUsed    新知任务在各日的分钟占用（用于容量叠加判断）
     * @param deadline   计划截止日
     * @param capFn      某日容量
     */
    public List<ReviewTask> generate(List<GreedyDispatcher.Placement> placements,
                                     Map<LocalDate, Integer> newUsed,
                                     LocalDate deadline,
                                     Function<LocalDate, Integer> capFn) {
        Map<LocalDate, Integer> used = new HashMap<>(newUsed);
        List<ReviewTask> result = new ArrayList<>();

        for (GreedyDispatcher.Placement placement : placements) {
            int est = ReviewIntervalPolicy.reviewMinutes(estOf(placement));
            if (est <= 0) {
                continue;
            }
            long daysLeft = ChronoUnit.DAYS.between(placement.date(), deadline);
            List<Integer> gaps = ReviewIntervalPolicy.gaps(daysLeft);
            for (int i = 0; i < gaps.size(); i++) {
                LocalDate date = placement.date().plusDays(gaps.get(i));
                int shift = 0;
                while (!date.isAfter(deadline)
                        && used.getOrDefault(date, 0) + est > capFn.apply(date) * reviewCapRatio
                        && shift < maxShiftDays) {
                    date = date.plusDays(1);
                    shift++;
                }
                if (date.isAfter(deadline)) {
                    break;
                }
                used.merge(date, est, Integer::sum);
                result.add(new ReviewTask(placement, i + 1, date, est));
            }
        }
        return result;
    }

    private int estOf(GreedyDispatcher.Placement placement) {
        Integer est = placement.task().getEstMinutes();
        return est == null ? 0 : est;
    }
}
