package com.timeplanner.plan.service;

import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.generator.PlanGenerator;
import com.timeplanner.plan.generator.RulePlanGenerator;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 异步生成编排单元测试（Mockito，不依赖数据库与 Spring 上下文）
 * 覆盖：RULE 直连 DRAFT；LLM 失败降级 RULE（L3 留痕）；全失败 → FAILED；非 GENERATING 跳过
 */
@ExtendWith(MockitoExtension.class)
class PlanGenerateServiceTest {

    @Mock
    private StudyPlanMapper studyPlanMapper;

    @Mock
    private PlanChatSessionMapper planChatSessionMapper;

    @Mock
    private PlanTreeService treeService;

    @Mock
    private LlmCallLogService logService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private StudyPlan generatingPlan() {
        StudyPlan p = new StudyPlan();
        p.setId(100L);
        p.setUserId(1L);
        p.setTitle("考研英语一");
        p.setGoalType(StudyPlan.GOAL_TYPE_EXAM);
        p.setDeadline(LocalDate.now().plusDays(90));
        p.setWeeklyHours(new BigDecimal("10"));
        p.setBaseLevel(StudyPlan.BASE_BASIC);
        p.setSubjects(List.of("英语", "政治"));
        p.setStatus(StudyPlan.STATUS_GENERATING);
        p.setCurrentVersion(1);
        return p;
    }

    private PlanGenerateService service(PlanGenerator primary, RulePlanGenerator rule) {
        return new PlanGenerateService(studyPlanMapper, planChatSessionMapper, primary, rule,
                new PlanRuleValidator(), treeService, logService, transactionManager, 2);
    }

    @Test
    @DisplayName("RULE 直连：生成 → L2 校验 → 条件抢占 DRAFT → 落树（同事务）")
    void ruleDirectToDraft() {
        RulePlanGenerator rule = new RulePlanGenerator();
        when(studyPlanMapper.selectById(100L)).thenReturn(generatingPlan());
        when(studyPlanMapper.markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(0))).thenReturn(1);

        service(rule, rule).generateAsync(100L);

        verify(studyPlanMapper).markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(0));
        verify(treeService).replaceTree(eq(100L), eq(1), any());
        verify(treeService, never()).deleteTree(anyLong());
        verify(logService, never()).recordFallback(any(), any(), any(), anyInt(), any());
    }

    @Test
    @DisplayName("L3 降级：LLM 链路异常 → RULE 兜底，条件推进 DRAFT + generator=RULE + RULE_FALLBACK 留痕")
    void llmFailureFallbackToRule() {
        PlanGenerator llm = mock(PlanGenerator.class);
        when(llm.generate(any())).thenThrow(new RuntimeException("模拟 LLM 调用失败"));
        when(studyPlanMapper.selectById(100L)).thenReturn(generatingPlan());
        when(studyPlanMapper.markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(0))).thenReturn(1);

        service(llm, new RulePlanGenerator()).generateAsync(100L);

        verify(studyPlanMapper).markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(0));
        verify(treeService).replaceTree(eq(100L), eq(1), any());
        verify(treeService, never()).deleteTree(anyLong());
        verify(logService).recordFallback(eq(1L), eq(100L), eq("EXAM"), eq(2), contains("模拟 LLM 调用失败"));
    }

    @Test
    @DisplayName("状态已变更（删除/超时）：守卫 0 行 → 不落树，不产生孤儿数据")
    void stateChangedDiscardsWithoutTreeWrite() {
        RulePlanGenerator rule = new RulePlanGenerator();
        when(studyPlanMapper.selectById(100L)).thenReturn(generatingPlan());
        when(studyPlanMapper.markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(0))).thenReturn(0);

        service(rule, rule).generateAsync(100L);

        verify(studyPlanMapper).markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(0));
        verify(treeService, never()).replaceTree(any(), any(), any());
        verify(treeService, never()).deleteTree(anyLong());
    }

    @Test
    @DisplayName("旧任务晚到：attempt 已被重试递增 → 结果作废，不落树")
    void staleAttemptDiscardsWithoutTreeWrite() {
        RulePlanGenerator rule = new RulePlanGenerator();
        StudyPlan plan = generatingPlan();
        plan.setGenerationAttempt(2);
        when(studyPlanMapper.selectById(100L)).thenReturn(plan);
        when(studyPlanMapper.markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(2))).thenReturn(0);

        service(rule, rule).generateAsync(100L);

        verify(studyPlanMapper).markDraftIfGeneratingAndAttempt(eq(100L), eq("RULE"), eq(2));
        verify(treeService, never()).replaceTree(any(), any(), any());
    }

    @Test
    @DisplayName("全失败：RULE 自身也异常 → 条件置 FAILED，不落树")
    void allFailedToFailed() {
        PlanGenerator llm = mock(PlanGenerator.class);
        when(llm.generate(any())).thenThrow(new RuntimeException("LLM 失败"));
        RulePlanGenerator brokenRule = mock(RulePlanGenerator.class);
        when(brokenRule.generate(any())).thenThrow(new RuntimeException("RULE 也失败"));
        when(studyPlanMapper.selectById(100L)).thenReturn(generatingPlan());
        when(studyPlanMapper.markFailedIfGenerating(100L)).thenReturn(1);

        service(llm, brokenRule).generateAsync(100L);

        verify(treeService, never()).replaceTree(any(), any(), any());
        verify(studyPlanMapper).markFailedIfGenerating(100L);
    }

    @Test
    @DisplayName("RULE 作为主生成器时自身失败 → FAILED（无降级对象）")
    void rulePrimaryFailureToFailed() {
        RulePlanGenerator brokenRule = mock(RulePlanGenerator.class);
        when(brokenRule.generate(any())).thenThrow(new RuntimeException("RULE 崩溃"));
        when(studyPlanMapper.selectById(100L)).thenReturn(generatingPlan());
        when(studyPlanMapper.markFailedIfGenerating(100L)).thenReturn(1);

        service(brokenRule, brokenRule).generateAsync(100L);

        verify(treeService, never()).replaceTree(any(), any(), any());
        verify(studyPlanMapper).markFailedIfGenerating(100L);
    }

    @Test
    @DisplayName("非 GENERATING 状态的记录不重复生成")
    void skipWhenNotGenerating() {
        RulePlanGenerator rule = new RulePlanGenerator();
        StudyPlan plan = generatingPlan();
        plan.setStatus(StudyPlan.STATUS_DRAFT);
        when(studyPlanMapper.selectById(100L)).thenReturn(plan);

        service(rule, rule).generateAsync(100L);

        verify(treeService, never()).replaceTree(any(), any(), any());
        verify(studyPlanMapper, never()).markDraftIfGeneratingAndAttempt(anyLong(), anyString(), anyInt());
    }
}
