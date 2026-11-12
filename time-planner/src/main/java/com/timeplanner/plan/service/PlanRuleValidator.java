package com.timeplanner.plan.service;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 规则校验引擎（三层防线之 L2）：对生成结果做量化校验与自动修正
 * 六项校验（修正均记入 corrections，供留痕与单测断言）：
 *  1. 阶段数 3~5：>5 截断尾部（任务并入第 5 阶段）；<3 收集全部任务均分重组为 3 段
 *  2. 单任务时长 clamp 30~180 分钟
 *  3. priority ∉{1,2,3} 置 2
 *  4. Σest > budget×1.1 时全任务按比例缩放至 budget
 *  5. 声明科目被任务覆盖 <80% 记 warning（不修正，预览页提示）
 *  6. 空标题任务 / 空任务阶段剔除
 */
@Component
public class PlanRuleValidator {

    private static final Logger log = LoggerFactory.getLogger(PlanRuleValidator.class);

    public static final int MIN_MINUTES = 30;
    public static final int MAX_MINUTES = 180;
    public static final int MIN_PHASES = 3;
    public static final int MAX_PHASES = 5;

    /** 校验结果：修正后的计划 + 修正项 + 警告项 */
    public record ValidationResult(PlanSuggestion suggestion, List<String> corrections, List<String> warnings) {
    }

    public ValidationResult validate(PlanSuggestion input, PlanContext ctx) {
        List<String> corrections = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // 6. 剔除空标题任务 / 空任务阶段（最先做，避免脏数据干扰后续计数）
        List<PhaseSuggestion> phases = new ArrayList<>();
        int droppedTasks = 0;
        for (PhaseSuggestion p : input.phases()) {
            List<TaskSuggestion> tasks = new ArrayList<>();
            for (TaskSuggestion t : p.tasks()) {
                if (t.title() == null || t.title().isBlank()) {
                    droppedTasks++;
                } else {
                    tasks.add(t);
                }
            }
            if (!tasks.isEmpty()) {
                phases.add(new PhaseSuggestion(p.name(), p.goal(), tasks));
            }
        }
        if (droppedTasks > 0) {
            corrections.add("剔除空标题任务 " + droppedTasks + " 条");
        }
        if (phases.size() < input.phases().size()) {
            corrections.add("剔除空任务阶段 " + (input.phases().size() - phases.size()) + " 个");
        }

        // 1. 阶段数 3~5
        if (phases.size() > MAX_PHASES) {
            List<PhaseSuggestion> kept = new ArrayList<>(phases.subList(0, MAX_PHASES));
            List<TaskSuggestion> tail = new ArrayList<>(kept.get(MAX_PHASES - 1).tasks());
            for (int i = MAX_PHASES; i < phases.size(); i++) {
                tail.addAll(phases.get(i).tasks());
            }
            PhaseSuggestion last = kept.get(MAX_PHASES - 1);
            kept.set(MAX_PHASES - 1, new PhaseSuggestion(last.name(), last.goal(), tail));
            corrections.add("阶段数 " + phases.size() + " 超过上限，截断为 5（尾部任务并入第 5 阶段）");
            phases = kept;
        } else if (phases.size() < MIN_PHASES && !phases.isEmpty()) {
            // 收集全部任务均分重组为 3 段（段数不超过任务总数）
            List<TaskSuggestion> all = new ArrayList<>();
            phases.forEach(p -> all.addAll(p.tasks()));
            int seg = Math.min(MIN_PHASES, all.size());
            List<PhaseSuggestion> rebuilt = new ArrayList<>();
            int per = all.size() / seg;
            int extra = all.size() % seg;
            int cursor = 0;
            for (int i = 0; i < seg; i++) {
                int size = per + (i < extra ? 1 : 0);
                rebuilt.add(new PhaseSuggestion("第" + (i + 1) + "阶段", "（阶段数不足，自动重组）",
                        new ArrayList<>(all.subList(cursor, cursor + size))));
                cursor += size;
            }
            corrections.add("阶段数 " + phases.size() + " 不足 3，全部任务均分重组为 " + seg + " 段");
            phases = rebuilt;
        }

        // 2/3. 单任务时长 clamp、priority 修正
        int clamped = 0;
        int priorityFixed = 0;
        List<PhaseSuggestion> normalized = new ArrayList<>();
        for (PhaseSuggestion p : phases) {
            List<TaskSuggestion> tasks = new ArrayList<>();
            for (TaskSuggestion t : p.tasks()) {
                int est = t.estMinutes() == null ? MIN_MINUTES : t.estMinutes();
                if (est < MIN_MINUTES || est > MAX_MINUTES) {
                    clamped++;
                    est = Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, est));
                }
                Integer pri = t.priority();
                if (pri == null || pri < 1 || pri > 3) {
                    priorityFixed++;
                    pri = 2;
                }
                tasks.add(new TaskSuggestion(t.subject(), t.title(), t.completionCriteria(), est, pri));
            }
            normalized.add(new PhaseSuggestion(p.name(), p.goal(), tasks));
        }
        phases = normalized;
        if (clamped > 0) {
            corrections.add("任务时长越界 clamp 到 30~180：" + clamped + " 条");
        }
        if (priorityFixed > 0) {
            corrections.add("优先级非法置为 2：" + priorityFixed + " 条");
        }

        // 4. 总量预算：Σest > budget×1.1 → 按比例缩放至 budget
        int sum = phases.stream().flatMap(p -> p.tasks().stream()).mapToInt(TaskSuggestion::estMinutes).sum();
        if (ctx.budgetMinutes() > 0 && sum > ctx.budgetMinutes() * 1.1) {
            double ratio = (double) ctx.budgetMinutes() / sum;
            List<PhaseSuggestion> scaled = new ArrayList<>();
            for (PhaseSuggestion p : phases) {
                List<TaskSuggestion> tasks = p.tasks().stream()
                        .map(t -> new TaskSuggestion(t.subject(), t.title(), t.completionCriteria(),
                                Math.max(1, (int) Math.round(t.estMinutes() * ratio)), t.priority()))
                        .toList();
                scaled.add(new PhaseSuggestion(p.name(), p.goal(), tasks));
            }
            corrections.add("总量 " + sum + " 分钟超预算，按比例 " + String.format("%.2f", ratio) + " 缩放至 "
                    + ctx.budgetMinutes() + " 分钟");
            phases = scaled;
        }

        // 5. 科目覆盖 <80% 仅 warning（不修正）
        List<String> declared = ctx.subjects();
        if (!declared.isEmpty()) {
            Set<String> covered = new HashSet<>();
            phases.forEach(p -> p.tasks().forEach(t -> {
                if (t.subject() != null) {
                    covered.add(t.subject());
                }
            }));
            long hit = declared.stream().filter(covered::contains).count();
            if (hit * 1.0 / declared.size() < 0.8) {
                List<String> missing = declared.stream().filter(s -> !covered.contains(s)).toList();
                warnings.add("以下声明科目未被任务覆盖：" + String.join("、", missing) + "，请在预览页补充或调整");
            }
        }

        PlanSuggestion result = new PlanSuggestion(input.planName(), phases);
        corrections.forEach(c -> log.info("[PlanRuleValidator] 修正：{}", c));
        warnings.forEach(w -> log.warn("[PlanRuleValidator] 警告：{}", w));
        return new ValidationResult(result, corrections, warnings);
    }
}
