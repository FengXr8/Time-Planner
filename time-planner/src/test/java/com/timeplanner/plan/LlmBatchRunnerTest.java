package com.timeplanner.plan;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.generator.PlanGenerator;
import com.timeplanner.plan.mapper.LlmCallLogMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 30 用例批量解析成功率验证（W11 验收口径：一次解析成功率 ≥90%，重试后 ≥98%）
 * 门控：需环境变量 DEEPSEEK_API_KEY 且 -Dllm.batch=true 才执行
 * 运行：mvn -B -Dtest=LlmBatchRunnerTest -Dllm.batch=true test
 */
@SpringBootTest(properties = "timeplanner.plan.generator=llm")
@EnabledIfEnvironmentVariable(named = "DEEPSEEK_API_KEY", matches = ".+")
@EnabledIfSystemProperty(named = "llm.batch", matches = "true")
class LlmBatchRunnerTest {

    @Autowired
    private PlanGenerator planGenerator;

    @Autowired
    private LlmCallLogMapper logMapper;

    @Test
    void batch30() {
        String[][] subjectsPool = {
                "[\"英语\",\"政治\"]", "[\"高数\",\"英语\"]", "[\"专业课\",\"英语\",\"政治\"]"
        };
        String[] levels = {"ZERO", "BASIC", "INTERMEDIATE"};
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 30; i++) {
            List<String> subjects = parseSubjects(subjectsPool[i % 3]);
            long daysLeft = 60 + i * 3L;
            long weeks = Math.max(1, daysLeft / 7);
            int budget = (int) (10.0 * weeks * 60 * 0.9);
            PlanContext ctx = new PlanContext("EXAM", "批量验证计划" + (i + 1), "EXAM",
                    LocalDate.now().plusDays(daysLeft), daysLeft, BigDecimal.TEN, 86,
                    levels[i % 3], subjects, "", budget, null, null);
            try {
                planGenerator.generate(ctx);
            } catch (Exception ignored) {
                // 解析重试耗尽也算一次失败样本，统计交给 llm_call_log
            }
        }

        // 统计：一次解析成功率 = retry_count=0 且 parse_success=1 的记录 / 30 次首调
        List<LlmCallLog> logs = logMapper.selectList(new QueryWrapper<LlmCallLog>()
                .ge("id", 0).orderByDesc("id").last("LIMIT 200"));
        long firstAttempts = logs.stream().filter(l -> l.getRetryCount() == 0).count();
        long firstSuccess = logs.stream().filter(l -> l.getRetryCount() == 0 && Integer.valueOf(1).equals(l.getParseSuccess())).count();
        long finalSuccess = logs.stream().filter(l -> Integer.valueOf(1).equals(l.getParseSuccess())).count();
        System.out.printf("[LlmBatch] 耗时%dms 首调%d 次，一次解析成功 %d（%.1f%%），最终成功 %d（%.1f%%）%n",
                System.currentTimeMillis() - t0, firstAttempts,
                firstSuccess, firstSuccess * 100.0 / Math.max(1, firstAttempts),
                finalSuccess, finalSuccess * 100.0 / 30.0);
    }

    private List<String> parseSubjects(String jsonArray) {
        return java.util.Arrays.stream(jsonArray.replace("[", "").replace("]", "")
                .replace("\"", "").split(",")).map(String::trim).toList();
    }
}
