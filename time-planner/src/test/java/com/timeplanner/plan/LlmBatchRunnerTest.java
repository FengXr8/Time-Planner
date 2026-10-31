package com.timeplanner.plan;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.LlmCallLogMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanGenerateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 30 用例批量解析成功率验证（验收口径：一次解析成功率 ≥90%，最终可用率 ≥98%）
 * 走完整 PlanGenerateService 三层防线（L1 解析重试 → L2 校验修正 → L3 RULE 兜底），
 * 统计来自 llm_call_log（解析）与 study_plan（最终状态）。
 * 门控：需环境变量 DEEPSEEK_API_KEY 且 -Dllm.batch=true 才执行
 * 运行：mvn -B surefire:test -Dtest=LlmBatchRunnerTest -Dllm.batch=true
 */
@SpringBootTest(properties = "timeplanner.plan.generator=llm")
@EnabledIfEnvironmentVariable(named = "DEEPSEEK_API_KEY", matches = ".+")
@EnabledIfSystemProperty(named = "llm.batch", matches = "true")
class LlmBatchRunnerTest {

    /** 测试归属用户（plan_d_test），仅用于外键与日志关联 */
    private static final Long TEST_USER_ID = 23L;

    @Autowired
    private PlanGenerateService generateService;

    @Autowired
    private StudyPlanMapper studyPlanMapper;

    @Autowired
    private LlmCallLogMapper logMapper;

    @Test
    void batch30() throws InterruptedException {
        String[] subjectsPool = {
                "[\"英语\",\"政治\"]", "[\"高数\",\"英语\"]", "[\"专业课\",\"英语\",\"政治\"]"
        };
        String[] levels = {"ZERO", "BASIC", "INTERMEDIATE"};

        // 统计基线：只计本次批次产生的日志，避免混入历史调用记录
        Object maxId = logMapper.selectObjs(new QueryWrapper<LlmCallLog>().select("MAX(id)"))
                .stream().findFirst().orElse(null);
        long baseId = maxId == null ? 0L : ((Number) maxId).longValue();
        long t0 = System.currentTimeMillis();

        List<Long> planIds = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            List<String> subjects = parseSubjects(subjectsPool[i % 3]);
            long daysLeft = 60 + i * 3L;

            StudyPlan plan = new StudyPlan();
            plan.setUserId(TEST_USER_ID);
            plan.setTitle("批量验证计划" + (i + 1));
            plan.setGoalType("EXAM");
            plan.setDeadline(LocalDate.now().plusDays(daysLeft));
            plan.setWeeklyHours(BigDecimal.TEN);
            plan.setBaseLevel(levels[i % 3]);
            plan.setSubjects(subjects);
            plan.setReferenceMaterial("");
            plan.setStatus(StudyPlan.STATUS_GENERATING);
            plan.setCurrentVersion(1);
            studyPlanMapper.insert(plan);
            planIds.add(plan.getId());

            // 异步触发完整生成链路（L1→L2→L3），线程池有界（max4+queue20），
            // 提交被拒时短暂等待后重试，保证 30 个任务全部入队
            boolean submitted = false;
            while (!submitted) {
                try {
                    generateService.generateAsync(plan.getId());
                    submitted = true;
                } catch (org.springframework.core.task.TaskRejectedException rej) {
                    Thread.sleep(1000);
                }
            }
        }

        // 轮询所有计划至终态（DRAFT / FAILED），总上限 900s
        // 墙钟 90s × 线程池 max4 并发，30 用例最坏 ≈ 675s+，留余量到 900s 避免提前截断出假数据
        long deadline = System.currentTimeMillis() + 900_000L;
        boolean allDone;
        do {
            allDone = true;
            for (Long pid : planIds) {
                StudyPlan p = studyPlanMapper.selectById(pid);
                if (StudyPlan.STATUS_GENERATING.equals(p.getStatus())) {
                    allDone = false;
                    break;
                }
            }
            if (!allDone) {
                Thread.sleep(3000);
            }
        } while (!allDone && System.currentTimeMillis() < deadline);

        // ---- 统计 ----
        // 口径说明：callWithRetry 的退避重试会以 retryCount=0 落一条 parseSuccess=0 的记录，
        // 若按 "retryCount==0" 直接统计，退避记录会混入"一次解析成功率"分母拉低指标。
        // 故改为按 planId 去重：每个计划取 retryCount 最小的一条作为"首发"，判断其是否成功。
        List<LlmCallLog> logs = logMapper.selectList(new QueryWrapper<LlmCallLog>().gt("id", baseId));

        // 按 planId 分组，取每组 retryCount 最小的记录作为该计划的"首发尝试"
        // 排除退避重试的中间记录（errorMsg 以"调用失败(退避重试"开头），它们不是真正的首发
        java.util.Map<Long, LlmCallLog> firstByPlan = new java.util.LinkedHashMap<>();
        for (LlmCallLog l : logs) {
            if (l.getPlanId() == null) continue;
            if (l.getErrorMsg() != null && l.getErrorMsg().startsWith("调用失败(退避重试")) continue;
            LlmCallLog prev = firstByPlan.get(l.getPlanId());
            if (prev == null || l.getRetryCount() < prev.getRetryCount()) {
                firstByPlan.put(l.getPlanId(), l);
            }
        }
        long firstAttempts = firstByPlan.size();
        long firstSuccess = firstByPlan.values().stream()
                .filter(l -> Integer.valueOf(1).equals(l.getParseSuccess())).count();

        // L1+重试：LLM 路径最终解析成功（含重试）的计划数（RULE_FALLBACK 不算 LLM 解析成功）
        // 同样按 planId 去重：该计划存在任一 parseSuccess=1 的 LLM 记录即视为解析成功
        long llmParseOk = logs.stream()
                .filter(l -> Integer.valueOf(1).equals(l.getParseSuccess()))
                .map(LlmCallLog::getPlanId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .count();

        // 终态：DRAFT = 可用（LLM 或 RULE 兜底），FAILED = 彻底失败
        long draft = 0, failed = 0, ruleFallback = 0;
        for (Long pid : planIds) {
            StudyPlan p = studyPlanMapper.selectById(pid);
            if (StudyPlan.STATUS_DRAFT.equals(p.getStatus())) {
                draft++;
                if (StudyPlan.GENERATOR_RULE.equals(p.getGenerator())) {
                    ruleFallback++;
                }
            } else if (StudyPlan.STATUS_FAILED.equals(p.getStatus())) {
                failed++;
            }
        }

        long totalMs = System.currentTimeMillis() - t0;
        System.out.printf("[LlmBatch] 耗时%dms 首调%d 次%n", totalMs, firstAttempts);
        System.out.printf("[LlmBatch] 一次解析成功 %d（%.1f%%），LLM 重试后解析成功 %d（%.1f%%）%n",
                firstSuccess, firstSuccess * 100.0 / Math.max(1, firstAttempts),
                llmParseOk, llmParseOk * 100.0 / 30.0);
        System.out.printf("[LlmBatch] L3 降级(RULE) %d，最终 DRAFT 可用 %d（%.1f%%），FAILED %d%n",
                ruleFallback, draft, draft * 100.0 / 30.0, failed);
    }

    private List<String> parseSubjects(String jsonArray) {
        return java.util.Arrays.stream(jsonArray.replace("[", "").replace("]", "")
                .replace("\"", "").split(",")).map(String::trim).toList();
    }
}
