package com.timeplanner.plan.generator;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PhaseSuggestion;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.dto.suggestion.TaskSuggestion;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 规则计划生成器（离线兜底 / 降级防线 L3）
 * 按"科目 × 阶段 × 基础水平"的确定性查表模板生成等长任务：
 *  - EXAM：基础巩固 → 强化训练 → 真题演练 → 考前冲刺，单元 60 分钟
 *  - SKILL：入门认知 → 基本功训练 → 进阶内容 → 展示应用准备，单元 45 分钟
 *  - daysLeft < 30 时压缩为 3 阶段
 * 时长落在 30~180 校验区间内，总量由整除保证 ≤ budgetMinutes
 */
@Service
public class RulePlanGenerator implements PlanGenerator {

    private static final String[] EXAM_PHASES = {"基础巩固期", "强化训练期", "真题演练期", "考前冲刺期"};
    private static final String[] EXAM_GOALS = {
            "全面过一遍考纲知识点，打牢基础", "专项题型突破，形成解题套路", "适应考试节奏，检验复习效果", "查漏补缺，稳定心态迎考"};
    private static final String[] EXAM_TASK_FMT = {
            "%s·基础巩固第%d单元：核心考点精讲+基础习题",
            "%s·强化训练第%d单元：题型专项训练+错题整理",
            "%s·真题演练第%d套：限时模考+逐题解析",
            "%s·冲刺串讲第%d讲：高频考点回顾+查漏补缺"};

    private static final String[] SKILL_PHASES = {"入门认知期", "基本功训练期", "进阶内容期", "展示应用准备期"};
    private static final String[] SKILL_GOALS = {
            "了解技能全貌，搭建学习环境", "通过高频重复形成熟练度", "学习进阶技巧，提升综合应用", "打磨成果，准备展示或应用输出"};
    private static final String[] SKILL_TASK_FMT = {
            "%s·入门认知第%d课：基本概念与工具环境",
            "%s·基本功第%d组：分解要点重复训练",
            "%s·进阶第%d课：组合技巧与应用练习",
            "%s·展示准备第%d项：成果打磨与模拟展示"};

    private static final int EXAM_UNIT = 60;
    private static final int SKILL_UNIT = 45;

    private static final String[] EXAM_CRITERIA_FMT = {
            "完成%s第%d单元基础习题，正确率≥70%%，整理错题笔记",
            "完成%s第%d单元专项题型训练，总结解题套路，正确率≥75%%",
            "限时完成%s第%d套真题，对照解析订正，得分率≥60%%",
            "回顾%s第%d讲高频考点，完成查漏补缺自测，覆盖全部错题"};
    private static final String[] SKILL_CRITERIA_FMT = {
            "跑通%s第%d课示例，能独立复述核心概念并产出笔记",
            "完成%s第%d组分解训练，连续 3 次无差错",
            "完成%s第%d课综合练习，产出可运行成果并附说明",
            "打磨%s第%d项成果，完成 1 次模拟展示并记录反馈"};

    @Override
    public String name() {
        return "RULE";
    }

    @Override
    public PlanSuggestion generate(PlanContext ctx) {
        boolean skill = "SKILL".equals(ctx.scene());
        String[] phaseNames = skill ? SKILL_PHASES : EXAM_PHASES;
        String[] goals = skill ? SKILL_GOALS : EXAM_GOALS;
        String[] fmts = skill ? SKILL_TASK_FMT : EXAM_TASK_FMT;
        String[] criteriaFmts = skill ? SKILL_CRITERIA_FMT : EXAM_CRITERIA_FMT;
        int phaseCount = ctx.daysLeft() < 30 ? 3 : 4;
        int unit = skill ? SKILL_UNIT : EXAM_UNIT;

        List<String> subjects = ctx.subjects().isEmpty() ? List.of("综合") : ctx.subjects();
        int subjectCount = subjects.size();
        // 每阶段每科目任务数：整除预算，保证 Σest ≤ budget
        int perPhaseSubject = Math.max(1, ctx.budgetMinutes() / phaseCount / subjectCount / unit);
        int total = phaseCount * subjectCount * perPhaseSubject;

        // priority 按全局任务顺序分配：前 60% 核心，其后 30% 重要，末 10% 可选
        List<PhaseSuggestion> phases = new ArrayList<>();
        int idx = 0;
        for (int p = 0; p < phaseCount; p++) {
            List<TaskSuggestion> tasks = new ArrayList<>();
            for (String subject : subjects) {
                for (int n = 1; n <= perPhaseSubject; n++) {
                    int priority = idx < total * 0.6 ? 1 : (idx < total * 0.9 ? 2 : 3);
                    idx++;
                    tasks.add(new TaskSuggestion(subject, String.format(fmts[p], subject, n),
                            String.format(criteriaFmts[p], subject, n), unit, priority));
                }
            }
            phases.add(new PhaseSuggestion(phaseNames[p], goals[p], tasks));
        }
        return new PlanSuggestion(ctx.goalTitle(), phases);
    }
}
