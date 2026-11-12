package com.timeplanner.plan.service;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.generator.PlanGenerator;
import com.timeplanner.plan.generator.RulePlanGenerator;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 异步计划生成编排（对应设计文档 §4.5 + §6 三层防线）
 * 链路：GENERATING → generator 生成（LLM 内含 L1 解析重试）→ L2 校验修正 → 落树 → DRAFT
 * L3 降级：LLM 链路异常 → RulePlanGenerator 兜底，generator=RULE 落库 + llm_call_log 记 RULE_FALLBACK
 * 任何异常整体捕获 → FAILED（前端轮询必见终态，不白屏）
 */
@Service
public class PlanGenerateService {

    private static final Logger log = LoggerFactory.getLogger(PlanGenerateService.class);

    private final StudyPlanMapper studyPlanMapper;
    private final PlanGenerator planGenerator;          // 主生成器（LLM @Primary 或 RULE）
    private final RulePlanGenerator rulePlanGenerator;  // L3 兜底
    private final PlanRuleValidator validator;
    private final PlanTreeService treeService;
    private final LlmCallLogService logService;
    private final int parseRetry;

    public PlanGenerateService(StudyPlanMapper studyPlanMapper, PlanGenerator planGenerator,
                               RulePlanGenerator rulePlanGenerator, PlanRuleValidator validator,
                               PlanTreeService treeService, LlmCallLogService logService,
                               @Value("${timeplanner.plan.parse-retry:2}") int parseRetry) {
        this.studyPlanMapper = studyPlanMapper;
        this.planGenerator = planGenerator;
        this.rulePlanGenerator = rulePlanGenerator;
        this.validator = validator;
        this.treeService = treeService;
        this.logService = logService;
        this.parseRetry = parseRetry;
    }

    @Async("planExecutor")
    public void generateAsync(Long planId) {
        try {
            StudyPlan plan = studyPlanMapper.selectById(planId);
            if (plan == null || !StudyPlan.STATUS_GENERATING.equals(plan.getStatus())) {
                return;
            }
            PlanContext ctx = PlanContext.from(plan);

            PlanSuggestion suggestion;
            String generatorTag;
            try {
                suggestion = planGenerator.generate(ctx);
                generatorTag = planGenerator.name();
            } catch (Exception genErr) {
                if (planGenerator instanceof RulePlanGenerator) {
                    throw genErr; // 规则实现自身失败无降级对象，直接 FAILED
                }
                // L3 降级：RULE 兜底，留痕 generator=RULE + RULE_FALLBACK
                log.warn("[PlanGenerate] planId={} LLM 链路失败，降级 RULE：{}", planId, genErr.getMessage());
                suggestion = rulePlanGenerator.generate(ctx);
                generatorTag = StudyPlan.GENERATOR_RULE;
                logService.recordFallback(plan.getUserId(), planId, ctx.scene(), parseRetry, genErr.getMessage());
            }

            PlanRuleValidator.ValidationResult vr = validator.validate(suggestion, ctx);
            treeService.replaceTree(planId, plan.getCurrentVersion(), vr.suggestion());

            // 条件状态推进：仅当仍为 GENERATING 且未删除时才置 DRAFT。
            // 与 deleteIfNotDispatched 配合实现删除竞争安全：若删除先一步置 deleted=1，
            // 此处返回 0 行，需回滚刚插入的阶段/任务树，避免孤儿数据。
            int affected = studyPlanMapper.markDraftIfGenerating(planId, generatorTag);
            if (affected == 0) {
                log.warn("[PlanGenerate] planId={} 生成完成但状态已变更（可能被删除），回滚已插入的树", planId);
                treeService.deleteTree(planId);
                return;
            }
            log.info("[PlanGenerate] planId={} 生成完成 generator={} 修正{}项 警告{}项",
                    planId, generatorTag, vr.corrections().size(), vr.warnings().size());
        } catch (Exception e) {
            log.error("[PlanGenerate] planId={} 生成异常，置为 FAILED", planId, e);
            markFailed(planId);
        }
    }

    /** 失败终态落库（拒绝策略触发时由调用方同步调用同一方法） */
    public void markFailed(Long planId) {
        StudyPlan upd = new StudyPlan();
        upd.setId(planId);
        upd.setStatus(StudyPlan.STATUS_FAILED);
        studyPlanMapper.updateById(upd);
    }
}
