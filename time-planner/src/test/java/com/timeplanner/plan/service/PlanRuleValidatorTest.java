package com.timeplanner.plan.service;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * L2 规则校验引擎单元测试：六项校验全覆盖
 */
class PlanRuleValidatorTest {

    private final PlanRuleValidator validator = new PlanRuleValidator();

    private PlanContext ctx(List<String> subjects, int budgetMinutes) {
        return new PlanContext("EXAM", "测试目标", "EXAM", LocalDate.now().plusDays(90), 90,
                new BigDecimal("10"), 86, "BASIC", subjects, "", budgetMinutes, 1L, 100L,
                "", "", "", "", "", "");
    }

    private TaskSuggestion task(String subject, String title, int est, int priority) {
        return new TaskSuggestion(subject, title, null, est, priority);
    }

    private PlanSuggestion suggestionOf(List<PhaseSuggestion> phases) {
        return new PlanSuggestion("测试计划", phases);
    }

    private PhaseSuggestion phase(String name, List<TaskSuggestion> tasks) {
        return new PhaseSuggestion(name, name + "目标", tasks);
    }

    @Test
    @DisplayName("空标题任务与空任务阶段被剔除")
    void dropEmpty() {
        PlanSuggestion s = suggestionOf(List.of(
                phase("阶段一", new ArrayList<>(List.of(
                        task("英语", "正常任务", 60, 1),
                        task("英语", "   ", 60, 1)))),
                phase("阶段二", new ArrayList<>()),
                phase("阶段三", new ArrayList<>(List.of(task("英语", "正常任务2", 60, 2))))));

        var vr = validator.validate(s, ctx(List.of("英语"), 10000));

        assertThat(vr.suggestion().phases()).hasSize(2); // 空阶段被剔除后 2 段（触发重组也在此校验，本例剩 2 段会再重组）
        long totalTasks = vr.suggestion().phases().stream().mapToLong(p -> p.tasks().size()).sum();
        assertThat(totalTasks).isEqualTo(2);
        assertThat(vr.corrections()).anyMatch(c -> c.contains("剔除空标题任务 1 条"));
        assertThat(vr.corrections()).anyMatch(c -> c.contains("剔除空任务阶段 1 个"));
    }

    @Test
    @DisplayName("阶段数 <3：全部任务均分重组为 3 段")
    void rebuildWhenTooFewPhases() {
        List<TaskSuggestion> tasks = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            tasks.add(task("英语", "任务" + i, 60, 2));
        }
        PlanSuggestion s = suggestionOf(List.of(phase("唯一阶段", tasks)));

        var vr = validator.validate(s, ctx(List.of("英语"), 10000));

        assertThat(vr.suggestion().phases()).hasSize(3);
        long totalTasks = vr.suggestion().phases().stream().mapToLong(p -> p.tasks().size()).sum();
        assertThat(totalTasks).isEqualTo(6); // 重组不丢任务
        assertThat(vr.corrections()).anyMatch(c -> c.contains("重组"));
    }

    @Test
    @DisplayName("阶段数 >5：截断为 5，尾部任务并入第 5 阶段")
    void truncateWhenTooManyPhases() {
        List<PhaseSuggestion> phases = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            phases.add(phase("阶段" + i, new ArrayList<>(List.of(task("英语", "任务" + i, 60, 2)))));
        }
        var vr = validator.validate(suggestionOf(phases), ctx(List.of("英语"), 10000));

        assertThat(vr.suggestion().phases()).hasSize(5);
        assertThat(vr.suggestion().phases().get(4).tasks()).hasSize(3); // 5+6+7 并入
        assertThat(vr.corrections()).anyMatch(c -> c.contains("截断为 5"));
    }

    @Test
    @DisplayName("单任务时长 clamp 到 30~180")
    void clampMinutes() {
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", List.of(task("英语", "太短", 10, 1))),
                phase("二", List.of(task("英语", "太长", 240, 1))),
                phase("三", List.of(task("英语", "正常", 60, 1)))));

        var vr = validator.validate(s, ctx(List.of("英语"), 10000));

        List<TaskSuggestion> all = vr.suggestion().phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all.get(0).estMinutes()).isEqualTo(30);
        assertThat(all.get(1).estMinutes()).isEqualTo(180);
        assertThat(all.get(2).estMinutes()).isEqualTo(60);
        assertThat(vr.corrections()).anyMatch(c -> c.contains("clamp"));
    }

    @Test
    @DisplayName("非法优先级置为 2")
    void fixPriority() {
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", List.of(task("英语", "A", 60, 9))),
                phase("二", List.of(task("英语", "B", 60, 0))),
                phase("三", List.of(task("英语", "C", 60, 1)))));

        var vr = validator.validate(s, ctx(List.of("英语"), 10000));

        List<TaskSuggestion> all = vr.suggestion().phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all.get(0).priority()).isEqualTo(2);
        assertThat(all.get(1).priority()).isEqualTo(2);
        assertThat(all.get(2).priority()).isEqualTo(1);
    }

    @Test
    @DisplayName("总量超预算 10%：全任务按比例缩放至预算内")
    void scaleToBudget() {
        // 10 任务 × 180 = 1800 分钟，预算 1000 → 超 1.1 倍，缩放后总量 ≤1000
        List<TaskSuggestion> tasks = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            tasks.add(task("英语", "任务" + i, 180, 2));
        }
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", tasks.subList(0, 4)),
                phase("二", tasks.subList(4, 7)),
                phase("三", tasks.subList(7, 10))));

        var vr = validator.validate(s, ctx(List.of("英语"), 1000));

        int sum = vr.suggestion().phases().stream().flatMap(p -> p.tasks().stream())
                .mapToInt(TaskSuggestion::estMinutes).sum();
        assertThat(sum).isLessThanOrEqualTo(1000);
        assertThat(vr.corrections()).anyMatch(c -> c.contains("缩放"));
    }

    @Test
    @DisplayName("科目覆盖不足 80%：记 warning 不修正")
    void subjectCoverageWarning() {
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", List.of(task("英语", "A", 60, 1))),
                phase("二", List.of(task("英语", "B", 60, 1))),
                phase("三", List.of(task("英语", "C", 60, 1)))));

        var vr = validator.validate(s, ctx(List.of("英语", "政治", "高数"), 10000));

        assertThat(vr.warnings()).anyMatch(w -> w.contains("政治") && w.contains("高数"));
        assertThat(vr.suggestion().phases()).hasSize(3); // 未被修正
    }

    @Test
    @DisplayName("任务总数超过 60：保留前 60 条并记修正")
    void capTaskCount() {
        List<TaskSuggestion> tasks = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            tasks.add(task("英语", "任务" + i, 60, 2));
        }
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", tasks.subList(0, 10)),
                phase("二", tasks.subList(10, 20)),
                phase("三", tasks.subList(20, 30)),
                phase("四", new ArrayList<>(tasks.subList(0, 10))),
                phase("五", new ArrayList<>(tasks.subList(0, 30)))));

        var vr = validator.validate(s, ctx(List.of("英语"), 100000));

        long total = vr.suggestion().phases().stream().mapToLong(p -> p.tasks().size()).sum();
        assertThat(total).isEqualTo(PlanRuleValidator.MAX_TASKS);
        assertThat(vr.corrections()).anyMatch(c -> c.contains("超过上限 60"));
    }

    @Test
    @DisplayName("SKILL 场景时长区间为 20~90，不被 EXAM 口径抬高")
    void skillSceneUsesOwnBounds() {
        PlanContext skill = new PlanContext("SKILL", "练琴", "SKILL", LocalDate.now().plusDays(90), 90,
                new BigDecimal("10"), 86, "BASIC", List.of("钢琴"), "", 100000, 1L, 100L,
                "", "", "", "", "", "");
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", List.of(task("钢琴", "音阶", 10, 1))),
                phase("二", List.of(task("钢琴", "练习曲", 120, 1))),
                phase("三", List.of(task("钢琴", "完整曲目", 60, 1)))));

        var vr = validator.validate(s, skill);

        List<TaskSuggestion> all = vr.suggestion().phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all.get(0).estMinutes()).isEqualTo(20);
        assertThat(all.get(1).estMinutes()).isEqualTo(90);
        assertThat(all.get(2).estMinutes()).isEqualTo(60);
        assertThat(vr.corrections()).anyMatch(c -> c.contains("20~90"));
    }

    @Test
    @DisplayName("缩放到预算后仍受 30 分钟下限约束：不产生低于下限的任务")
    void scaleKeepsMinimumMinutes() {
        List<TaskSuggestion> tasks = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            tasks.add(task("英语", "任务" + i, 180, 2));
        }
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", tasks.subList(0, 3)),
                phase("二", tasks.subList(3, 6)),
                phase("三", tasks.subList(6, 10))));

        var vr = validator.validate(s, ctx(List.of("英语"), 100));

        List<TaskSuggestion> all = vr.suggestion().phases().stream().flatMap(p -> p.tasks().stream()).toList();
        assertThat(all).allSatisfy(t -> assertThat(t.estMinutes()).isGreaterThanOrEqualTo(30));
        assertThat(vr.corrections()).anyMatch(c -> c.contains("下限"));
    }

    @Test
    @DisplayName("科目按包含关系匹配：数学 与 高等数学 不误报")
    void subjectVariantNotWarned() {
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", List.of(task("高等数学", "极限", 60, 1))),
                phase("二", List.of(task("高等数学", "导数", 60, 2))),
                phase("三", List.of(task("高等数学", "积分", 60, 3)))));

        var vr = validator.validate(s, ctx(List.of("数学"), 10000));

        assertThat(vr.warnings()).isEmpty();
    }

    @Test
    @DisplayName("全部合规时无修正无警告")
    void passCleanly() {
        PlanSuggestion s = suggestionOf(List.of(
                phase("一", List.of(task("英语", "A", 60, 1))),
                phase("二", List.of(task("政治", "B", 90, 2))),
                phase("三", List.of(task("高数", "C", 120, 3)))));

        var vr = validator.validate(s, ctx(List.of("英语", "政治", "高数"), 10000));

        assertThat(vr.corrections()).isEmpty();
        assertThat(vr.warnings()).isEmpty();
    }
}
