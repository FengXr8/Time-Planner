package com.timeplanner.plan.service;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模块 D v2 第二波：L2 校验增项（设计文档 §6.2）。
 * 约定：任务类型以标题前缀【输入】/【做题】/【背诵】/【输出】标注；目标强度保底科目格式「保底:科目A、科目B」。
 * 全部增项只在维度槽位可解析时生效，槽位为空时跳过（不影响表单通道与 RULE 兜底计划）。
 */
class PlanRuleValidatorV2Test {

    private final PlanRuleValidator validator = new PlanRuleValidator();

    @Test
    @DisplayName("科目覆盖率：待考科目缺一即提示（已过科目在落库时已剔除，不参与）")
    void missingSubjectIsWarned() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "【输入】职业理念：教育观精讲", 60, 2))),
                phase("强化", List.of(task("综合素质", "【做题】基本能力：写作训练", 60, 2))),
                phase("冲刺", List.of(task("综合素质", "【背诵】职业道德：规范背诵", 60, 2))));

        var vr = validator.validate(s, ctx(List.of("综合素质", "教育知识与能力"), "", ""));

        assertThat(vr.warnings()).anyMatch(w -> w.contains("科目覆盖不全") && w.contains("教育知识与能力"));
    }

    @Test
    @DisplayName("模块覆盖：诊断自评里的模块没有对应任务即提示")
    void uncoveredModuleIsWarned() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "【输入】职业理念：教育观精讲", 60, 2))),
                phase("强化", List.of(task("综合素质", "【做题】职业理念：真题训练", 60, 2))),
                phase("冲刺", List.of(task("综合素质", "【背诵】职业理念：考点背诵", 60, 2))));

        var vr = validator.validate(s, ctx(List.of("综合素质"), "",
                "职业理念:较熟,教育法律法规:没学过"));

        assertThat(vr.warnings()).anyMatch(w -> w.contains("模块覆盖不全") && w.contains("教育法律法规"));
    }

    @Test
    @DisplayName("任务类型分布：taskType 结构化值全为 INPUT 时提示补充做题/背诵/输出（不依赖标题前缀）")
    void allInputTasksIsWarned() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(
                        task("综合素质", "职业理念：教育观精讲", 60, 2, TaskType.INPUT),
                        task("综合素质", "文化素养：常识串讲", 60, 2, TaskType.INPUT))),
                phase("强化", List.of(task("综合素质", "基本能力：写作讲解", 60, 2, TaskType.INPUT))),
                phase("冲刺", List.of(task("综合素质", "职业道德：规范讲解", 60, 2, TaskType.INPUT))));

        var vr = validator.validate(s, ctx(List.of("综合素质"), "", ""));

        assertThat(vr.warnings()).anyMatch(w -> w.contains("任务类型单一"));
    }

    @Test
    @DisplayName("任务类型分布：taskType 为 null（RULE 兜底/手工计划）时不参与校验、不误报")
    void nullTaskTypeIsSkipped() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "职业理念：教育观精讲", 60, 2))),
                phase("强化", List.of(task("综合素质", "基本能力：写作训练", 60, 2))),
                phase("冲刺", List.of(task("综合素质", "职业道德：规范背诵", 60, 2))));

        var vr = validator.validate(s, ctx(List.of("综合素质"), "", ""));

        assertThat(vr.warnings()).noneMatch(w -> w.contains("任务类型单一"));
    }

    @Test
    @DisplayName("目标强度映射：保底科目任务优先级不是 1 时提示保底策略失效")
    void guaranteedSubjectPriorityIsWarned() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "【输入】职业理念：教育观精讲", 60, 2),
                        task("教育知识与能力", "【做题】教育学基础：真题", 60, 2))),
                phase("强化", List.of(task("综合素质", "【做题】基本能力：写作训练", 60, 2),
                        task("教育知识与能力", "【背诵】德育：原则背诵", 60, 2))),
                phase("冲刺", List.of(task("综合素质", "【背诵】职业道德：规范背诵", 60, 2),
                        task("教育知识与能力", "【输出】教学：设计题输出", 60, 2))));

        var vr = validator.validate(s, ctx(List.of("综合素质", "教育知识与能力"),
                "保底:综合素质", ""));

        assertThat(vr.warnings()).anyMatch(w -> w.contains("目标强度未落地") && w.contains("保底科目"));
    }

    @Test
    @DisplayName("增项合规：科目/模块全覆盖、类型多样、保底科目为核心 → 无增项警告")
    void compliantExamPlanHasNoV2Warning() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "职业理念：教育观精讲", 60, 1, TaskType.INPUT),
                        task("教育知识与能力", "教育学基础：框架梳理", 60, 2, TaskType.INPUT))),
                phase("强化", List.of(task("综合素质", "职业理念：真题训练", 60, 1, TaskType.PRACTICE),
                        task("教育知识与能力", "德育：案例分析", 60, 2, TaskType.PRACTICE))),
                phase("冲刺", List.of(task("综合素质", "职业道德：规范背诵", 60, 1, TaskType.RECITE),
                        task("教育知识与能力", "教学：设计题输出", 60, 2, TaskType.OUTPUT))));

        var vr = validator.validate(s, ctx(List.of("综合素质", "教育知识与能力"),
                "保底:综合素质", "职业理念:较熟,教育学基础:没学过"));

        assertThat(vr.warnings()).noneMatch(w -> w.contains("科目覆盖不全")
                || w.contains("模块覆盖不全") || w.contains("任务类型单一") || w.contains("目标强度未落地"));
    }

    /* ------------------------------ 第四波：保底量化 / 分数档风险 ------------------------------ */

    @Test
    @DisplayName("保底任务量：保底科目任务少于其余科目合计时提示（v3 新增的确定性占比检查）")
    void guaranteedSubjectVolumeIsWarned() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "职业理念：教育观精讲", 60, 1, TaskType.INPUT),
                        task("教育知识与能力", "教育学基础：框架梳理", 60, 3, TaskType.INPUT))),
                phase("强化", List.of(task("教育知识与能力", "德育：案例分析", 60, 3, TaskType.PRACTICE))),
                phase("冲刺", List.of(task("教育知识与能力", "教学：设计题输出", 60, 3, TaskType.OUTPUT))));

        var vr = validator.validate(s, ctx(List.of("综合素质", "教育知识与能力"),
                "保底:综合素质", ""));

        assertThat(vr.warnings()).anyMatch(w -> w.contains("目标强度未落地") && w.contains("少于其余科目"));
    }

    @Test
    @DisplayName("分数档风险：550+ 且剩余 ≤10 周记 SCORE_TARGET_RISKY；周期充足或非分数档不告警")
    void scoreTargetRiskyWarnsWhenWeeksShort() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("听力", "短篇新闻：导语抓取精讲", 60, 2, TaskType.INPUT),
                        task("阅读", "选词填空：词性判定", 60, 2, TaskType.INPUT))),
                phase("强化", List.of(task("听力", "长对话：场景词预判", 60, 2, TaskType.PRACTICE),
                        task("阅读", "仔细阅读：细节定位", 60, 2, TaskType.PRACTICE))),
                phase("冲刺", List.of(task("写作与翻译", "短文写作：限时成文", 60, 2, TaskType.OUTPUT),
                        task("阅读", "长篇匹配：整套计时", 60, 2, TaskType.PRACTICE))));

        assertThat(validator.validate(s, ctxDays(56, "550+ 冲高分")).warnings())
                .anyMatch(w -> w.contains("SCORE_TARGET_RISKY"));
        assertThat(validator.validate(s, ctxDays(120, "550+ 冲高分")).warnings())
                .noneMatch(w -> w.contains("SCORE_TARGET_RISKY"));
        assertThat(validator.validate(s, ctxDays(56, "500 稳妥")).warnings())
                .noneMatch(w -> w.contains("SCORE_TARGET_RISKY"));
    }

    @Test
    @DisplayName("保底覆盖全部待考科目：语义退化为全过，不再报优先级/任务量未落地（E9 场景）")
    void allSubjectsGuaranteedSkipsIntensityChecks() {
        PlanSuggestion s = suggestion(
                phase("基础", List.of(task("综合素质", "职业理念：教育观精讲", 60, 2, TaskType.INPUT),
                        task("教育知识与能力", "教育学基础：框架梳理", 60, 3, TaskType.INPUT))),
                phase("强化", List.of(task("综合素质", "基本能力：写作训练", 60, 2, TaskType.PRACTICE),
                        task("教育知识与能力", "德育：案例分析", 60, 2, TaskType.PRACTICE))),
                phase("冲刺", List.of(task("综合素质", "职业道德：规范背诵", 60, 2, TaskType.RECITE),
                        task("教育知识与能力", "教学：设计题输出", 60, 2, TaskType.OUTPUT))));

        var vr = validator.validate(s, ctx(List.of("综合素质", "教育知识与能力"),
                "保底:综合素质、教育知识与能力", ""));

        assertThat(vr.warnings()).noneMatch(w -> w.contains("目标强度未落地"));
    }

    /* ------------------------------ 构造辅助 ------------------------------ */

    private static PlanContext ctx(List<String> subjects, String intensity, String moduleDiagnosis) {
        return new PlanContext("EXAM", "教资笔试", "EXAM", LocalDate.now().plusDays(90), 90,
                new BigDecimal("14"), 120, "BASIC", subjects, "", 10000, 1L, 1L,
                "高中", "笔试", "", intensity, moduleDiagnosis, "");
    }

    private static PlanContext ctxDays(long days, String intensity) {
        return new PlanContext("EXAM", "四级备考", "EXAM", LocalDate.now().plusDays(days), days,
                new BigDecimal("10"), 90, "BASIC", List.of("听力", "阅读", "写作与翻译"), "", 10000, 1L, 1L,
                "", "", "", intensity, "", "");
    }

    private static PlanSuggestion suggestion(PhaseSuggestion... phases) {
        return new PlanSuggestion("教资笔试计划", List.of(phases));
    }

    private static PhaseSuggestion phase(String name, List<TaskSuggestion> tasks) {
        return new PhaseSuggestion(name, "阶段目标", tasks);
    }

    private static TaskSuggestion task(String subject, String title, int minutes, int priority) {
        return task(subject, title, minutes, priority, null);
    }

    private static TaskSuggestion task(String subject, String title, int minutes, int priority,
                                       TaskType taskType) {
        return new TaskSuggestion(subject, title, "完成并自检", minutes, priority, taskType);
    }
}
