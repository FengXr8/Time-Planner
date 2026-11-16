package com.timeplanner.plan.service;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.generator.PlanGenerator;
import com.timeplanner.plan.generator.RulePlanGenerator;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final PlanChatSessionMapper chatSessionMapper;
    private final PlanGenerator planGenerator;          // 主生成器（LLM @Primary 或 RULE）
    private final RulePlanGenerator rulePlanGenerator;  // L3 兜底
    private final PlanRuleValidator validator;
    private final PlanTreeService treeService;
    private final LlmCallLogService logService;
    private final int parseRetry;
    private final TransactionTemplate transactionTemplate;

    public PlanGenerateService(StudyPlanMapper studyPlanMapper,
                               PlanChatSessionMapper chatSessionMapper,
                               PlanGenerator planGenerator,
                               RulePlanGenerator rulePlanGenerator, PlanRuleValidator validator,
                               PlanTreeService treeService, LlmCallLogService logService,
                               PlatformTransactionManager transactionManager,
                               @Value("${timeplanner.plan.parse-retry:2}") int parseRetry) {
        this.studyPlanMapper = studyPlanMapper;
        this.chatSessionMapper = chatSessionMapper;
        this.planGenerator = planGenerator;
        this.rulePlanGenerator = rulePlanGenerator;
        this.validator = validator;
        this.treeService = treeService;
        this.logService = logService;
        this.parseRetry = parseRetry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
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

            // attempt 快照作为栅栏：生成期间若发生重试/接管（attempt+1），本次结果直接作废。
            int attempt = plan.getGenerationAttempt() == null ? 0 : plan.getGenerationAttempt();

            // 状态守卫与落树放在同一事务：先以 status+attempt 条件抢占终态，再写树，
            // 保证"树可见"与"DRAFT 可见"同时提交；守卫失败则一行都不写，避免污染新一轮结果。
            final String tag = generatorTag;
            Boolean applied = transactionTemplate.execute(status -> {
                int affected = studyPlanMapper.markDraftIfGeneratingAndAttempt(planId, tag, attempt);
                if (affected == 0) {
                    return false;
                }
                treeService.replaceTree(planId, plan.getCurrentVersion(), vr.suggestion());
                return true;
            });
            if (!Boolean.TRUE.equals(applied)) {
                log.warn("[PlanGenerate] planId={} attempt={} 结果已过期或状态已变更，丢弃本次生成结果",
                        planId, attempt);
                return;
            }
            log.info("[PlanGenerate] planId={} 生成完成 generator={} 修正{}项 警告{}项",
                    planId, generatorTag, vr.corrections().size(), vr.warnings().size());
            closeChatSession(plan);
        } catch (Exception e) {
            log.error("[PlanGenerate] planId={} 生成异常，置为 FAILED", planId, e);
            markFailed(planId);
            StudyPlan failedPlan = studyPlanMapper.selectById(planId);
            if (failedPlan != null) closeChatSession(failedPlan);
        }
    }

    /**
     * 计划到终态（DRAFT/FAILED）后自动关闭关联对话会话。
     * 让前端 localStorage 恢复会话时自动跳过，避免下次进来就卡在 GENERATING。
     */
    private void closeChatSession(StudyPlan plan) {
        Long sessionId = plan.getChatSessionId();
        if (sessionId == null) return;
        int rows = chatSessionMapper.closeGenerating(sessionId);
        if (rows == 1) {
            log.info("[PlanGenerate] planId={} chatSessionId={} 自动关闭", plan.getId(), sessionId);
        } else if (rows > 0) {
            // 0 行 = 已被 close 或从未 GENERATING（竞态），不告警
        }
    }

    /** 失败终态落库（拒绝策略触发时由调用方同步调用同一方法），仅对仍在生成中的计划生效 */
    public boolean markFailed(Long planId) {
        int affected = studyPlanMapper.markFailedIfGenerating(planId);
        if (affected == 0) {
            log.info("[PlanGenerate] planId={} 已不在 GENERATING，跳过 FAILED 写入", planId);
        }
        return affected > 0;
    }
}
