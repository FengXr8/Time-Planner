package com.timeplanner.plan.dispatch;

import java.util.List;

/**
 * 复习间隔与时长纯函数（模块 E，无 I/O，便于单测）
 *
 * 间隔依据 Cepeda et al.(2006)：复习间隔约为「学习→考试」间隔的 10%~20%，
 * 取 1/3/7/15 天的经典序列，剩余天数越少保留的轮次越少（临考压缩远期复习）。
 */
public final class ReviewIntervalPolicy {

    private ReviewIntervalPolicy() {
    }

    /** 按源任务「下发日 → 截止日」剩余天数返回复习间隔（天） */
    public static List<Integer> gaps(long daysLeft) {
        if (daysLeft >= 60) {
            return List.of(1, 3, 7, 15);
        }
        if (daysLeft >= 30) {
            return List.of(1, 3, 7);
        }
        return List.of(1, 3);
    }

    /** 复习时长 = min(30, ⌊源 × 25%⌋)：复习是唤醒不是重学，30 分钟封顶 */
    public static int reviewMinutes(int sourceMinutes) {
        return Math.min(30, (int) Math.floor(sourceMinutes * 0.25));
    }
}
