package com.timeplanner.plan.service;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    /** SKILL 场景按技能训练口径收敛：单次 20~90 分钟，与 SKILL 提示词模板一致 */
    public static final int SKILL_MIN_MINUTES = 20;
    public static final int SKILL_MAX_MINUTES = 90;
    public static final int MIN_PHASES = 3;
    public static final int MAX_PHASES = 5;
    /** 任务总数硬上限：提示词之外的最后一道护栏，避免超大计划拖垮排程与前端渲染 */
    public static final int MAX_TASKS = 60;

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

        // 1.5 任务总数上限 60：按各阶段占比均摊保留
        //     （原“顺序截断”在长周期 RULE 兜底计划上会把 4 阶段全部压进第 1 阶段，
        //      导致阶段数塌缩为 1、单阶段远超 20 条；此处按比例保留以维持阶段结构）
        int totalTasks = phases.stream().mapToInt(p -> p.tasks().size()).sum();
        if (totalTasks > MAX_TASKS) {
            int assigned = 0;
            int removed = 0;
            List<PhaseSuggestion> capped = new ArrayList<>();
            for (int i = 0; i < phases.size(); i++) {
                PhaseSuggestion p = phases.get(i);
                int n = p.tasks().size();
                int quota = i == phases.size() - 1
                        ? MAX_TASKS - assigned
                        : (int) Math.round((double) n * MAX_TASKS / totalTasks);
                quota = Math.max(0, Math.min(n, Math.min(quota, MAX_TASKS - assigned)));
                if (quota > 0) {
                    capped.add(new PhaseSuggestion(p.name(), p.goal(),
                            new ArrayList<>(p.tasks().subList(0, quota))));
                }
                assigned += quota;
                removed += n - quota;
            }
            phases = capped;
            corrections.add("任务总数 " + totalTasks + " 超过上限 " + MAX_TASKS
                    + "，按阶段占比裁剪 " + removed + " 条");
        }

        // 2/3. 单任务时长 clamp（按场景取值区间）、priority 修正
        int minMinutes = minMinutes(ctx.scene());
        int maxMinutes = maxMinutes(ctx.scene());
        int clamped = 0;
        int priorityFixed = 0;
        List<PhaseSuggestion> normalized = new ArrayList<>();
        for (PhaseSuggestion p : phases) {
            List<TaskSuggestion> tasks = new ArrayList<>();
            for (TaskSuggestion t : p.tasks()) {
                int est = t.estMinutes() == null ? minMinutes : t.estMinutes();
                if (est < minMinutes || est > maxMinutes) {
                    clamped++;
                    est = Math.max(minMinutes, Math.min(maxMinutes, est));
                }
                Integer pri = t.priority();
                if (pri == null || pri < 1 || pri > 3) {
                    priorityFixed++;
                    pri = 2;
                }
                tasks.add(new TaskSuggestion(t.subject(), t.title(), t.completionCriteria(), est, pri,
                        t.taskType()));
            }
            normalized.add(new PhaseSuggestion(p.name(), p.goal(), tasks));
        }
        phases = normalized;
        if (clamped > 0) {
            corrections.add("任务时长越界 clamp 到 " + minMinutes + "~" + maxMinutes + "：" + clamped + " 条");
        }
        if (priorityFixed > 0) {
            corrections.add("优先级非法置为 2：" + priorityFixed + " 条");
        }

        // 4. 总量预算：Σest > budget×1.1 → 按比例缩放至 budget（缩放后再次 clamp，避免低于场景下限）
        int sum = phases.stream().flatMap(p -> p.tasks().stream()).mapToInt(TaskSuggestion::estMinutes).sum();
        if (ctx.budgetMinutes() > 0 && sum > ctx.budgetMinutes() * 1.1) {
            double ratio = (double) ctx.budgetMinutes() / sum;
            List<PhaseSuggestion> scaled = new ArrayList<>();
            for (PhaseSuggestion p : phases) {
                List<TaskSuggestion> tasks = p.tasks().stream()
                        .map(t -> new TaskSuggestion(t.subject(), t.title(), t.completionCriteria(),
                                Math.max(minMinutes, Math.min(maxMinutes,
                                        (int) Math.round(t.estMinutes() * ratio))), t.priority(),
                                t.taskType()))
                        .toList();
                scaled.add(new PhaseSuggestion(p.name(), p.goal(), tasks));
            }
            corrections.add("总量 " + sum + " 分钟超预算，按比例 " + String.format("%.2f", ratio) + " 缩放至 "
                    + ctx.budgetMinutes() + " 分钟");
            phases = scaled;
            int scaledSum = phases.stream().flatMap(p -> p.tasks().stream())
                    .mapToInt(TaskSuggestion::estMinutes).sum();
            if (scaledSum > ctx.budgetMinutes() * 1.1) {
                corrections.add("缩放后受单任务 " + minMinutes + " 分钟下限约束，总量仍为 " + scaledSum
                        + " 分钟（高于预算），已保留并提示用户调整任务数");
            }
        }

        // 5. 科目覆盖 <80% 仅 warning（不修正）；按去空格 + 包含关系匹配，兼容"数学/高等数学"等变体
        List<String> declared = ctx.subjects();
        if (!declared.isEmpty()) {
            Set<String> covered = new HashSet<>();
            phases.forEach(p -> p.tasks().forEach(t -> {
                String s = normalizeSubject(t.subject());
                if (!s.isEmpty()) {
                    covered.add(s);
                }
            }));
            long hit = declared.stream().filter(d -> covers(covered, d)).count();
            if (hit * 1.0 / declared.size() < 0.8) {
                List<String> missing = declared.stream().filter(d -> !covers(covered, d)).toList();
                warnings.add("以下声明科目未被任务覆盖：" + String.join("、", missing) + "，请在预览页补充或调整");
            }
        }

        // 7. §6.2 v2 EXAM 增项（科目/模块覆盖、任务类型分布、目标强度映射）
        validateExamAdditions(ctx, phases, corrections, warnings);

        PlanSuggestion result = new PlanSuggestion(input.planName(), phases);
        corrections.forEach(c -> log.info("[PlanRuleValidator] 修正：{}", c));
        warnings.forEach(w -> log.warn("[PlanRuleValidator] 警告：{}", w));
        return new ValidationResult(result, corrections, warnings);
    }

    /* ------------------------------ §6.2 v2 EXAM 增项 ------------------------------ */

    /**
     * L2 增项（设计文档 §6.2）。全部为"可解析才校验"：槽位为空、任务未标注类型、
     * 科目/模块无法匹配时一律跳过 —— 保证表单通道、存量计划与 RULE 兜底计划不被误报。
     */
    private void validateExamAdditions(PlanContext ctx, List<PhaseSuggestion> phases,
                                       List<String> corrections, List<String> warnings) {
        if (!"EXAM".equalsIgnoreCase(ctx.scene())) {
            return;
        }

        // 1. 科目覆盖率：目标科目（已过科目在落库时已剔除）每个都必须有任务，漏一科即提示
        List<String> declared = ctx.subjects();
        if (!declared.isEmpty()) {
            Set<String> covered = coveredSubjects(phases);
            List<String> missing = declared.stream().filter(d -> !covers(covered, d)).toList();
            if (!missing.isEmpty()) {
                warnings.add("科目覆盖不全：以下科目没有任何任务——" + String.join("、", missing));
            }
        }

        // 2. 模块覆盖：分模块自评里出现的模块，至少要有一条任务标题命中
        List<String> modules = diagnosisModules(ctx.moduleDiagnosis());
        if (!modules.isEmpty()) {
            List<String> uncovered = modules.stream()
                    .filter(m -> phases.stream().flatMap(p -> p.tasks().stream())
                            .noneMatch(t -> normalizeSubject(t.title()).contains(normalizeSubject(m))))
                    .toList();
            if (!uncovered.isEmpty()) {
                warnings.add("模块覆盖不全：以下诊断模块没有对应任务——" + String.join("、", uncovered));
            }
        }

        // 3. 任务类型分布：读结构化 taskType（不做标题正则解析），已标注任务不允许清一色"输入"
        Map<TaskType, Integer> byType = new LinkedHashMap<>();
        int marked = 0;
        for (PhaseSuggestion p : phases) {
            for (TaskSuggestion t : p.tasks()) {
                if (t.taskType() != null) {
                    marked++;
                    byType.merge(t.taskType(), 1, Integer::sum);
                }
            }
        }
        if (marked >= 3 && byType.getOrDefault(TaskType.PRACTICE, 0) == 0
                && byType.getOrDefault(TaskType.RECITE, 0) == 0
                && byType.getOrDefault(TaskType.OUTPUT, 0) == 0) {
            warnings.add("任务类型单一：已标注的 " + marked
                    + " 条任务全部为「输入」类，缺少做题/背诵/输出，建议在预览页补充");
        }

        // 4. 目标强度映射：保底勾选科目的任务应为 priority=1，且任务量多于其余科目
        List<String> guaranteed = guaranteedSubjects(ctx.intensity());
        // 保底科目已覆盖全部待考科目时（如其余科目均已通过），保底语义退化为"全过"，
        // priority 与任务量无法再区分主次——跳过该项检查，避免必然误报
        boolean allGuaranteed = !guaranteed.isEmpty() && ctx.subjects() != null && !ctx.subjects().isEmpty()
                && ctx.subjects().stream().allMatch(s -> guaranteed.stream()
                .anyMatch(g -> covers(Set.of(normalizeSubject(s)), g)));
        if (!guaranteed.isEmpty() && !allGuaranteed) {
            List<String> notCore = new ArrayList<>();
            List<String> nonGuaranteedCore = new ArrayList<>();
            int guaranteedTasks = 0;
            int otherTasks = 0;
            for (PhaseSuggestion p : phases) {
                for (TaskSuggestion t : p.tasks()) {
                    boolean hit = guaranteed.stream().anyMatch(g -> covers(Set.of(normalizeSubject(t.subject())), g));
                    int pri = t.priority() == null ? 2 : t.priority();
                    if (hit) {
                        guaranteedTasks++;
                    } else {
                        otherTasks++;
                    }
                    if (hit && pri != 1) {
                        notCore.add(t.title());
                    } else if (!hit && pri == 1) {
                        nonGuaranteedCore.add(t.title());
                    }
                }
            }
            if (!notCore.isEmpty()) {
                warnings.add("目标强度未落地：保底科目有 " + notCore.size()
                        + " 条任务优先级不是 1（核心），保底策略可能失效");
            }
            if (!nonGuaranteedCore.isEmpty()) {
                warnings.add("目标强度未落地：未勾选科目有 " + nonGuaranteedCore.size()
                        + " 条任务被标为核心（priority=1），高于保底科目");
            }
            // 任务量占比（确定性检查）：保底科目单科平均任务量应不少于其余科目
            if (otherTasks > 0 && guaranteedTasks < otherTasks) {
                warnings.add("目标强度未落地：保底科目任务 " + guaranteedTasks + " 条，少于其余科目 "
                        + otherTasks + " 条（保底科目应占多数）");
            }
        }

        // 4.1 分数档风险（仅告警不改计划）：如 CET「550+ 冲高分」，目标分 ≥550 且剩余周数 ≤10
        Integer scoreTarget = scoreTarget(ctx.intensity());
        long weeksLeft = Math.max(1, ctx.daysLeft() / 7);
        if (scoreTarget != null && scoreTarget >= 550 && weeksLeft <= 10) {
            warnings.add("SCORE_TARGET_RISKY：目标 " + scoreTarget + " 分 + 剩余 " + weeksLeft
                    + " 周，按当前周期冲高分风险偏高（建议延长周期或下调分数档）");
        }

        // 5. 单阶段任务上限 20（§6.1 生成约束）：超出提示拆分，不硬改以免破坏阶段语义
        for (PhaseSuggestion p : phases) {
            if (p.tasks().size() > 20) {
                warnings.add("阶段「" + p.name() + "」有 " + p.tasks().size()
                        + " 条任务，超过单阶段上限 20，建议拆分到相邻阶段");
            }
        }
    }

    private static Set<String> coveredSubjects(List<PhaseSuggestion> phases) {
        Set<String> covered = new HashSet<>();
        phases.forEach(p -> p.tasks().forEach(t -> {
            String s = normalizeSubject(t.subject());
            if (!s.isEmpty()) {
                covered.add(s);
            }
        }));
        return covered;
    }

    /** 诊断自评文本 → 模块名列表：兼容「模块名:较熟」「模块名：较熟」「模块名」三种写法 */
    private static List<String> diagnosisModules(String text) {
        List<String> modules = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return modules;
        }
        for (String token : text.split("[,，;；\\n]+")) {
            String s = token.trim();
            if (s.isEmpty()) {
                continue;
            }
            int idx = s.indexOf(':');
            if (idx < 0) {
                idx = s.indexOf('：');
            }
            String name = idx > 0 ? s.substring(0, idx).trim() : s;
            if (!name.isEmpty() && !modules.contains(name)) {
                modules.add(name);
            }
        }
        return modules;
    }

    /**
     * 从目标强度文本里取分数档（如「550+ 冲高分」→ 550）；无「三位数+」形态返回 null。
     * 与考试无关的通用解析，教资的全过/分科求稳/保底 不会命中。
     */
    private static Integer scoreTarget(String intensity) {
        if (intensity == null || intensity.isBlank()) {
            return null;
        }
        Matcher m = SCORE_TARGET.matcher(intensity);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    private static final Pattern SCORE_TARGET = Pattern.compile("(\\d{3})\\s*\\+");

    /** 目标强度 → 保底勾选科目：约定格式「保底:科目一、科目二」；"全过/分科求稳" 无具体科目时跳过 */    private static List<String> guaranteedSubjects(String intensity) {
        if (intensity == null || intensity.isBlank() || !intensity.contains("保底")) {
            return List.of();
        }
        int idx = intensity.indexOf(':');
        if (idx < 0) {
            idx = intensity.indexOf('：');
        }
        if (idx < 0) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String token : intensity.substring(idx + 1).split("[、,，;；/]+")) {
            String s = token.trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    private static int minMinutes(String scene) {
        return "SKILL".equalsIgnoreCase(scene) ? SKILL_MIN_MINUTES : MIN_MINUTES;
    }

    private static int maxMinutes(String scene) {
        return "SKILL".equalsIgnoreCase(scene) ? SKILL_MAX_MINUTES : MAX_MINUTES;
    }

    private static String normalizeSubject(String subject) {
        return subject == null ? "" : subject.replaceAll("\\s+", "").toLowerCase();
    }

    private static boolean covers(Set<String> covered, String declared) {
        String d = normalizeSubject(declared);
        return !d.isEmpty() && covered.stream().anyMatch(c -> c.contains(d) || d.contains(c));
    }
}
