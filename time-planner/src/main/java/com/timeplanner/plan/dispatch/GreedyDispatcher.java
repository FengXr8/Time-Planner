package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.entity.PlanTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 均摊装填（模块 E，确定性算法，无 LLM）
 *
 * 三层装填：
 *  1. 严格留复习预算：Σ ≤ budget(d) = cap(d) × new-task-ratio
 *  2. 放宽到满容量：Σ ≤ cap(d)，吃掉给复习预留的部分
 *  3. 空日独占：当天空 && 独占次数未超 ceil(N × 0.2)（可超过周均日容量，但不超过单日硬顶）
 *
 * 排序键：phaseSeq 升序 → priority 升序 → id 升序，同组内按学科轮转分散。
 * cursor 不回退，保证阶段之间的时间递进。
 */
@Component
public class GreedyDispatcher {

    private static final Logger log = LoggerFactory.getLogger(GreedyDispatcher.class);

    /** 独占次数上限比例：ceil(任务数 × 0.2) */
    private static final double SOLO_RATIO = 0.2;

    private final int subjectRepeatDays;
    /** 单任务绝对上限（daily-cap-minutes）：超过它才是真正装不下，不允许独占 */
    private final int soloCapMinutes;

    public GreedyDispatcher(
            @Value("${timeplanner.plan.dispatch.subject-repeat-days:3}") int subjectRepeatDays,
            @Value("${timeplanner.plan.daily-cap-minutes:300}") int soloCapMinutes) {
        this.subjectRepeatDays = subjectRepeatDays;
        this.soloCapMinutes = soloCapMinutes;
    }

    /** 待装填任务 + 所属阶段序号（PlanTask 只存 phaseId，阶段顺序由调用方补齐） */
    public record Candidate(PlanTask task, int phaseSeq) {
    }

    /** 一条装填结果；solo=true 表示靠空日独占排入 */
    public record Placement(PlanTask task, int phaseSeq, LocalDate date, boolean solo) {
    }

    /** 装填结果汇总 */
    public record Outcome(List<Placement> placements, List<PlanTask> delayed,
                          int soloCount, int soloLimit, String capacityWarning) {
    }

    public Outcome dispatch(List<Candidate> candidates,
                            Function<LocalDate, Integer> capFn,
                            Function<LocalDate, Integer> budgetFn,
                            LocalDate from,
                            LocalDate deadline) {
        return dispatch(candidates, capFn, budgetFn, from, deadline, Map.of());
    }

    /**
     * @param initialUsed 该计划在 from 之后已被占用的日容量（恢复/重排时传入），
     *                    新任务不得与已存在任务叠车
     */
    public Outcome dispatch(List<Candidate> candidates,
                            Function<LocalDate, Integer> capFn,
                            Function<LocalDate, Integer> budgetFn,
                            LocalDate from,
                            LocalDate deadline,
                            Map<LocalDate, Integer> initialUsed) {
        return dispatch(candidates, capFn, budgetFn, from, deadline, initialUsed, true);
    }

    /**
     * @param allowSolo 是否允许空日独占兜底。初次确认/恢复/重新排期传 true（兜住院容量低于单任务时长的病态场景）；
     *                  滚动重排传 false（重排不应继承初次确认的独占来悄悄突破周投入上限，方案 §6）。
     *                  allowSolo=false 时第 3 层独占分支整体跳过，装不进的任务一律进 delayed。
     */
    public Outcome dispatch(List<Candidate> candidates,
                            Function<LocalDate, Integer> capFn,
                            Function<LocalDate, Integer> budgetFn,
                            LocalDate from,
                            LocalDate deadline,
                            Map<LocalDate, Integer> initialUsed,
                            boolean allowSolo) {
        List<Placement> placements = new ArrayList<>();
        List<PlanTask> delayed = new ArrayList<>();
        Map<LocalDate, Integer> used = new HashMap<>(initialUsed);
        Map<String, LocalDate> lastSubjectDate = new HashMap<>();

        int soloLimit = (int) Math.ceil(candidates.size() * SOLO_RATIO);
        int soloUsed = 0;
        LocalDate cursor = from;

        for (Candidate candidate : order(candidates)) {
            PlanTask task = candidate.task();
            int est = estOf(task);
            LocalDate placed = place(est, cursor, deadline, used, budgetFn);
            boolean solo = false;
            if (placed == null) {
                placed = place(est, cursor, deadline, used, capFn);
            }
            if (placed == null && allowSolo && canSolo(est, cursor, deadline, used, soloUsed, soloLimit)) {
                used.merge(cursor, est, Integer::sum);
                placed = cursor;
                solo = true;
                soloUsed++;
            }
            if (placed == null) {
                delayed.add(task);
                continue;
            }
            if (solo) {
                // 独占日已占用，游标推进一天；否则后续任务会反复撞在同一天
                cursor = cursor.plusDays(1);
            } else {
                // 不回退：保持阶段递进的时间单调性
                cursor = placed;
            }
            placements.add(new Placement(task, candidate.phaseSeq(), placed, solo));
            logSubjectRepeat(task, placed, lastSubjectDate);
        }

        String warning = soloUsed > 0
                ? String.format("每日容量约 %d 分钟，低于单任务时长，已有 %d 个任务各占一天。"
                        + "建议提高每周可投入时间，或延长截止日期。",
                        capFn.apply(from), soloUsed)
                : null;
        return new Outcome(placements, delayed, soloUsed, soloLimit, warning);
    }

    /** 从 fromCursor 起找第一个装得下的日期；找不到返回 null */
    private LocalDate place(int est, LocalDate fromCursor, LocalDate deadline,
                            Map<LocalDate, Integer> used,
                            Function<LocalDate, Integer> limitFn) {
        for (LocalDate d = fromCursor; !d.isAfter(deadline); d = d.plusDays(1)) {
            int limit = limitFn.apply(d);
            int loaded = used.getOrDefault(d, 0);
            if (loaded + est <= limit) {
                used.put(d, loaded + est);
                return d;
            }
        }
        return null;
    }

    /**
     * 空日独占：当天完全空 && 独占次数未超上限 && 单任务不超过硬顶（daily-cap-minutes）。
     *
     * 刻意不校验 est ≤ 基于 weeklyHours 算出的日容量：独占存在的意义正是兜住「容量低于单任务时长」
     * 的病态场景（如 weeklyHours=3 时 cap≈25min，而规则生成的任务最短 30min），
     * 若再加这层校验，该场景会退化为全部 DELAYED。
     * 只有 est > 绝对硬顶（默认 300min）才算真装不下；超载风险由 soloLimit + capacityWarning 兜住。
     */
    private boolean canSolo(int est, LocalDate cursor, LocalDate deadline,
                            Map<LocalDate, Integer> used,
                            int soloUsed, int soloLimit) {
        return soloUsed < soloLimit
                && !cursor.isAfter(deadline)
                && used.getOrDefault(cursor, 0) == 0
                && est <= soloCapMinutes;
    }

    private int estOf(PlanTask task) {
        return task.getEstMinutes() == null ? 0 : task.getEstMinutes();
    }

    /** phaseSeq → priority → id 排序；同组内按学科轮转，避免同科连续堆叠 */
    private List<Candidate> order(List<Candidate> candidates) {
        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator
                .comparingInt(Candidate::phaseSeq)
                .thenComparingInt(c -> priorityOf(c.task()))
                .thenComparing(c -> c.task().getId()));

        List<Candidate> ordered = new ArrayList<>(sorted.size());
        int i = 0;
        while (i < sorted.size()) {
            int j = i + 1;
            while (j < sorted.size() && sameGroup(sorted.get(i), sorted.get(j))) {
                j++;
            }
            ordered.addAll(disperseBySubject(sorted.subList(i, j)));
            i = j;
        }
        return ordered;
    }

    private boolean sameGroup(Candidate a, Candidate b) {
        return a.phaseSeq() == b.phaseSeq()
                && priorityOf(a.task()) == priorityOf(b.task());
    }

    private int priorityOf(PlanTask task) {
        return task.getPriority() == null ? PlanTask.PRIORITY_IMPORTANT : task.getPriority();
    }

    /** 组内按学科轮转：每个学科依次取一条，重复直到取完 */
    private List<Candidate> disperseBySubject(List<Candidate> group) {
        Map<String, Deque<Candidate>> buckets = new LinkedHashMap<>();
        for (Candidate c : group) {
            buckets.computeIfAbsent(subjectOf(c.task()), k -> new ArrayDeque<>()).add(c);
        }
        List<Candidate> out = new ArrayList<>(group.size());
        boolean drained = false;
        while (!drained) {
            drained = true;
            for (Deque<Candidate> bucket : buckets.values()) {
                if (!bucket.isEmpty()) {
                    out.add(bucket.poll());
                    drained = false;
                }
            }
        }
        return out;
    }

    private String subjectOf(PlanTask task) {
        return task.getSubject() == null ? "" : task.getSubject();
    }

    /** 同科目间隔软约束：只记日志，不重排（硬约束会拉高装填失败率） */
    private void logSubjectRepeat(PlanTask task, LocalDate date,
                                  Map<String, LocalDate> lastSubjectDate) {
        String subject = subjectOf(task);
        LocalDate previous = lastSubjectDate.put(subject, date);
        if (previous != null && ChronoUnit.DAYS.between(previous, date) < subjectRepeatDays) {
            log.warn("[Dispatch] 同学科间隔偏近：subject={} 上次={} 本次={}（软约束，不重排）",
                    subject, previous, date);
        }
    }
}
