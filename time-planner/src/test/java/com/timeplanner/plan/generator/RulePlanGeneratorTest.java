package com.timeplanner.plan.generator;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 规则生成器单元测试：确定性输出（阶段数/单元时长/总量预算/优先级分布/天数压缩）
 */
class RulePlanGeneratorTest {

    private final RulePlanGenerator generator = new RulePlanGenerator();

    private PlanContext ctx(String scene, long daysLeft, double weeklyHours, List<String> subjects) {
        long weeks = Math.max(1, daysLeft / 7);
        int budget = (int) (weeklyHours * weeks * 60 * 0.9);
        return new PlanContext(scene, "目标", scene, LocalDate.now().plusDays(daysLeft), daysLeft,
                BigDecimal.valueOf(weeklyHours), (int) Math.round(weeklyHours * 60 / 7),
                "BASIC", subjects, "", budget, 1L, 100L,
                "", "", "", "", "", "");
    }

    @Test
    @DisplayName("EXAM：4 阶段、60 分钟单元、总量不超预算、标题含科目")
    void examPlan() {
        PlanContext ctx = ctx("EXAM", 90, 10, List.of("英语", "政治"));
        PlanSuggestion s = generator.generate(ctx);

        assertThat(generator.name()).isEqualTo("RULE");
        assertThat(s.planName()).isEqualTo("目标");
        assertThat(s.phases()).hasSize(4);
        assertThat(s.phases().get(0).name()).isEqualTo("基础巩固期");

        List<TaskSuggestion> all = s.phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all).isNotEmpty();
        assertThat(all).allMatch(t -> t.estMinutes() == 60);
        assertThat(all).allMatch(t -> t.title().contains(t.subject()));
        int sum = all.stream().mapToInt(TaskSuggestion::estMinutes).sum();
        assertThat(sum).isLessThanOrEqualTo(ctx.budgetMinutes());
    }

    @Test
    @DisplayName("SKILL：45 分钟单元、4 阶段（入门认知→展示应用）")
    void skillPlan() {
        PlanContext ctx = ctx("SKILL", 120, 8, List.of("吉他"));
        PlanSuggestion s = generator.generate(ctx);

        assertThat(s.phases()).hasSize(4);
        assertThat(s.phases().get(0).name()).isEqualTo("入门认知期");
        assertThat(s.phases().get(3).name()).isEqualTo("展示应用准备期");
        List<TaskSuggestion> all = s.phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all).allMatch(t -> t.estMinutes() == 45);
    }

    @Test
    @DisplayName("daysLeft < 30：压缩为 3 阶段")
    void compressedWhenNearDeadline() {
        PlanContext ctx = ctx("EXAM", 20, 10, List.of("英语"));
        PlanSuggestion s = generator.generate(ctx);
        assertThat(s.phases()).hasSize(3);
        assertThat(s.phases().get(2).name()).isEqualTo("真题演练期");
    }

    @Test
    @DisplayName("优先级分布：前 60% 核心、30% 重要、末 10% 可选")
    void priorityDistribution() {
        PlanContext ctx = ctx("EXAM", 90, 10, List.of("英语", "政治"));
        PlanSuggestion s = generator.generate(ctx);
        List<TaskSuggestion> all = s.phases().stream().flatMap(p -> p.tasks().stream()).toList();

        long core = all.stream().filter(t -> t.priority() == 1).count();
        long optional = all.stream().filter(t -> t.priority() == 3).count();
        assertThat(core).isGreaterThanOrEqualTo((long) (all.size() * 0.5)); // 核心占大头
        assertThat(optional).isGreaterThan(0);                              // 存在可选
        assertThat(core + optional).isLessThanOrEqualTo(all.size());
    }

    @Test
    @DisplayName("预算极小时仍保证每阶段每科目至少 1 个任务")
    void minimalBudget() {
        PlanContext ctx = ctx("EXAM", 90, 0.5, List.of("英语", "政治", "高数"));
        PlanSuggestion s = generator.generate(ctx);
        List<TaskSuggestion> all = s.phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all).hasSize(4 * 3); // 4 阶段 × 3 科目 × 1 任务
    }
}
