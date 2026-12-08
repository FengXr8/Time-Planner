package com.timeplanner.plan;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.LlmCallLogMapper;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanGenerateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 模块 D v2 收尾：30 用例 v2 基线（EXAM 教资 15 + SKILL 15，含 v2 维度真值）。
 * 与 v1 基线（LlmBatchRunnerTest）同口径：完整三层防线 L1→L2→L3，统计来自 llm_call_log。
 *
 * 与 v1 的差异：
 *  - 用例带 exam_dimensions（学段/备考段/已过科目/目标强度/分模块自评/练习频率），
 *    subjects 直接写"剔除已过科目后的待考科目"，与对话落库形态一致；
 *  - 串行执行（每用例跑完再下一个）：L2 修正/警告只写应用日志不落库，
 *    串行后可按 "==== {code} begin/end ====" 标记切段归属，逐用例统计六项+四项增项触发；
 *  - 逐用例 CSV 落 target/v2-baseline.csv，供报告直接引用。
 *
 * 门控：需环境变量 DEEPSEEK_API_KEY 且 -Dllm.batch=true。
 * 运行：mvn -B surefire:test -Dtest=LlmV2BatchRunnerTest -Dllm.batch=true
 */
@SpringBootTest(properties = "timeplanner.plan.generator=llm")
@EnabledIfEnvironmentVariable(named = "DEEPSEEK_API_KEY", matches = ".+")
@EnabledIfSystemProperty(named = "llm.batch", matches = "true")
class LlmV2BatchRunnerTest {

    private static final Long TEST_USER_ID = 23L;
    /** 单用例终态等待上限（秒）：LLM 最坏合法链约 7.6 分钟，此处给 8 分钟硬顶 */
    private static final int CASE_TIMEOUT_SECONDS = 480;

    @Autowired
    private PlanGenerateService generateService;
    @Autowired
    private StudyPlanMapper studyPlanMapper;
    @Autowired
    private LlmCallLogMapper logMapper;
    @Autowired
    private PlanTaskMapper taskMapper;

    private record Spec(String code, String goalType, String title, List<String> subjects,
                        int days, String weeklyHours, String baseLevel, Map<String, String> dims) {
    }

    private record CaseResult(String code, Long planId, String status, String generator,
                              int tasks, int typedTasks, long wallMs,
                              long firstAttempts, long firstSuccess, String finalSource,
                              long llmCalls, long promptTokens, long completionTokens,
                              Long latencyMs, String errorMsg) {
    }

    @Test
    void batch30V2() throws Exception {
        // 可选：-Dllm.batch.only=K2 只跑指定用例（模板/配置微调后的定点复跑，避免整批重跑）
        String only = System.getProperty("llm.batch.only", "");
        List<Spec> specs = specs().stream()
                .filter(s -> only.isBlank() || only.equalsIgnoreCase(s.code()))
                .toList();
        List<CaseResult> results = new ArrayList<>();
        long t0 = System.currentTimeMillis();

        for (Spec spec : specs) {
            results.add(runOne(spec));
        }

        long totalMs = System.currentTimeMillis() - t0;
        report(results, totalMs);
    }

    /* ------------------------------ 单用例执行 ------------------------------ */

    private CaseResult runOne(Spec spec) throws InterruptedException {
        long baseId = maxLogId();

        StudyPlan plan = new StudyPlan();
        plan.setUserId(TEST_USER_ID);
        plan.setTitle("V2基线 " + spec.code() + " " + spec.title());
        plan.setGoalType(spec.goalType());
        plan.setDeadline(LocalDate.now().plusDays(spec.days()));
        plan.setWeeklyHours(new BigDecimal(spec.weeklyHours()));
        plan.setBaseLevel(spec.baseLevel());
        plan.setSubjects(spec.subjects());
        plan.setReferenceMaterial("");
        plan.setExamDimensions(spec.dims().isEmpty() ? null : spec.dims());
        plan.setStatus(StudyPlan.STATUS_GENERATING);
        plan.setCurrentVersion(1);
        studyPlanMapper.insert(plan);

        System.out.printf("==== %s begin planId=%d ====%n", spec.code(), plan.getId());
        long start = System.currentTimeMillis();
        boolean submitted = false;
        while (!submitted) {
            try {
                generateService.generateAsync(plan.getId());
                submitted = true;
            } catch (org.springframework.core.task.TaskRejectedException rej) {
                Thread.sleep(1000);
            }
        }

        StudyPlan done = waitTerminal(plan.getId());
        long wallMs = System.currentTimeMillis() - start;
        System.out.printf("==== %s end status=%s generator=%s ====%n",
                spec.code(), done.getStatus(), done.getGenerator());

        List<LlmCallLog> logs = logMapper.selectList(new QueryWrapper<LlmCallLog>().gt("id", baseId));
        List<LlmCallLog> mine = logs.stream().filter(l -> Objects.equals(l.getPlanId(), plan.getId())).toList();

        // 首发口径与 v1 一致：排除退避重试中间记录，取 retryCount 最小的一条
        LlmCallLog first = mine.stream()
                .filter(l -> l.getErrorMsg() == null || !l.getErrorMsg().startsWith("调用失败(退避重试"))
                .min(Comparator.comparingInt(l -> l.getRetryCount() == null ? 0 : l.getRetryCount()))
                .orElse(null);
        long firstAttempts = first == null ? 0 : 1;
        long firstSuccess = first != null && Integer.valueOf(1).equals(first.getParseSuccess()) ? 1 : 0;

        List<LlmCallLog> llmCalls = mine.stream()
                .filter(l -> !LlmCallLog.SOURCE_RULE_FALLBACK.equals(l.getFinalSource())).toList();
        long prompt = llmCalls.stream().mapToLong(l -> l.getPromptTokens() == null ? 0 : l.getPromptTokens()).sum();
        long completion = llmCalls.stream().mapToLong(l -> l.getCompletionTokens() == null ? 0 : l.getCompletionTokens()).sum();
        Long latency = llmCalls.stream().map(LlmCallLog::getLatencyMs).filter(Objects::nonNull)
                .map(Long::valueOf).reduce(Long::sum).orElse(null);
        String finalSource = mine.stream().map(LlmCallLog::getFinalSource).filter(Objects::nonNull)
                .reduce((a, b) -> b).orElse("");
        String error = mine.stream().map(LlmCallLog::getErrorMsg).filter(Objects::nonNull)
                .reduce((a, b) -> a + " | " + b).orElse("");

        int tasks = Math.toIntExact(taskMapper.selectCount(
                new QueryWrapper<PlanTask>().eq("plan_id", plan.getId())));
        int typed = Math.toIntExact(taskMapper.selectCount(
                new QueryWrapper<PlanTask>().eq("plan_id", plan.getId()).isNotNull("task_type")));

        CaseResult r = new CaseResult(spec.code(), plan.getId(), done.getStatus(), done.getGenerator(),
                tasks, typed, wallMs, firstAttempts, firstSuccess, finalSource,
                llmCalls.size(), prompt, completion, latency, error);
        System.out.printf("[V2Batch] %s planId=%d %s/%s 任务%d(typed%d) 墙钟%dms 首发解析%s LLM调用%d次 token %d+%d %s%n",
                r.code(), r.planId(), r.status(), r.generator(), r.tasks(), r.typedTasks(), r.wallMs(),
                firstSuccess == 1 ? "成功" : "失败", r.llmCalls(), r.promptTokens(), r.completionTokens(),
                r.errorMsg().isEmpty() ? "" : ("错误=" + r.errorMsg()));
        return r;
    }

    private StudyPlan waitTerminal(Long planId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + CASE_TIMEOUT_SECONDS * 1000L;
        while (System.currentTimeMillis() < deadline) {
            StudyPlan p = studyPlanMapper.selectById(planId);
            if (!StudyPlan.STATUS_GENERATING.equals(p.getStatus())) {
                return p;
            }
            Thread.sleep(2000);
        }
        return studyPlanMapper.selectById(planId);
    }

    private long maxLogId() {
        Object maxId = logMapper.selectObjs(new QueryWrapper<LlmCallLog>().select("MAX(id)"))
                .stream().findFirst().orElse(null);
        return maxId == null ? 0L : ((Number) maxId).longValue();
    }

    /* ------------------------------ 汇总报告 ------------------------------ */

    private void report(List<CaseResult> results, long totalMs) throws Exception {
        long firstAttempts = results.stream().mapToLong(CaseResult::firstAttempts).sum();
        long firstSuccess = results.stream().mapToLong(CaseResult::firstSuccess).sum();
        long draft = results.stream().filter(r -> StudyPlan.STATUS_DRAFT.equals(r.status())).count();
        long failed = results.stream().filter(r -> StudyPlan.STATUS_FAILED.equals(r.status())).count();
        long ruleFallback = results.stream().filter(r -> StudyPlan.GENERATOR_RULE.equals(r.generator())).count();
        long llmFinal = results.stream().filter(r -> StudyPlan.STATUS_DRAFT.equals(r.status())
                && !StudyPlan.GENERATOR_RULE.equals(r.generator())).count();

        List<Long> walls = results.stream().map(CaseResult::wallMs).sorted().toList();
        List<Long> latencies = results.stream().map(CaseResult::latencyMs).filter(Objects::nonNull).sorted().toList();
        long promptSum = results.stream().mapToLong(CaseResult::promptTokens).sum();
        long completionSum = results.stream().mapToLong(CaseResult::completionTokens).sum();
        long calls = results.stream().mapToLong(CaseResult::llmCalls).sum();

        StringBuilder sb = new StringBuilder();
        sb.append("code,planId,status,generator,tasks,typedTasks,wallMs,firstParseSuccess,finalSource,llmCalls,promptTokens,completionTokens,latencyMsSum,errorMsg\n");
        for (CaseResult r : results) {
            sb.append(String.format("%s,%d,%s,%s,%d,%d,%d,%d,%s,%d,%d,%d,%s,%s%n",
                    r.code(), r.planId(), r.status(), r.generator(), r.tasks(), r.typedTasks(), r.wallMs(),
                    r.firstSuccess(), r.finalSource(), r.llmCalls(), r.promptTokens(), r.completionTokens(),
                    r.latencyMs() == null ? "" : String.valueOf(r.latencyMs()),
                    r.errorMsg().replaceAll("[,\\r\\n]+", " ")));
        }
        Path csv = Path.of("target", "v2-baseline.csv");
        Files.writeString(csv, sb.toString());

        System.out.printf("[V2Batch] ======== 汇总（30 用例 v2 基线，总耗时 %dms） ========%n", totalMs);
        System.out.printf("[V2Batch] 一次解析成功 %d/%d（%.1f%%）%n",
                firstSuccess, firstAttempts, firstSuccess * 100.0 / Math.max(1, firstAttempts));
        System.out.printf("[V2Batch] 最终 DRAFT 可用 %d（%.1f%%），其中 LLM 路径 %d、RULE 降级 %d、FAILED %d%n",
                draft, draft * 100.0 / results.size(), llmFinal, ruleFallback, failed);
        System.out.printf("[V2Batch] 计划级墙钟 P50=%dms P95=%dms；LLM 累计延迟 P50=%s P95=%s%n",
                percentile(walls, 50), percentile(walls, 95),
                latencies.isEmpty() ? "-" : String.valueOf(percentile(latencies, 50)),
                latencies.isEmpty() ? "-" : String.valueOf(percentile(latencies, 95)));
        System.out.printf("[V2Batch] token：LLM 调用共 %d 次，prompt 均值 %.0f、completion 均值 %.0f（合计 %d+%d）%n",
                calls, calls == 0 ? 0 : (double) promptSum / calls, calls == 0 ? 0 : (double) completionSum / calls,
                promptSum, completionSum);
        System.out.println("[V2Batch] 逐用例 CSV 已写 " + csv.toAbsolutePath());
        for (CaseResult r : results) {
            if (!StudyPlan.STATUS_DRAFT.equals(r.status()) || StudyPlan.GENERATOR_RULE.equals(r.generator())) {
                System.out.printf("[V2Batch][异常用例] %s planId=%d status=%s generator=%s 原因=%s%n",
                        r.code(), r.planId(), r.status(), r.generator(), r.errorMsg());
            }
        }
    }

    private static long percentile(List<Long> sorted, int p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, idx)));
    }

    /* ------------------------------ 30 用例（教资 15 + SKILL 15） ------------------------------ */

    private static final String ALL_WEAK = "职业理念:没学过,教育法律法规:没学过,教育基础知识和基本原理:没学过,基本能力:没学过";
    private static final String MIXED = "职业理念:学过忘了,教育法律法规:没学过,教育基础知识和基本原理:学过忘了,基本能力:较熟";
    private static final String MOSTLY_GOOD = "职业理念:较熟,教育法律法规:较熟,教育基础知识和基本原理:学过忘了,基本能力:较熟";
    private static final String ALL_GOOD = "职业理念:较熟,教育法律法规:较熟,教育基础知识和基本原理:较熟,基本能力:较熟";

    private static final List<String> KG = List.of("综合素质", "保教知识与能力");
    private static final List<String> PRIMARY = List.of("综合素质", "教育教学知识与能力");
    private static final List<String> MIDDLE = List.of("综合素质", "教育知识与能力", "学科知识与教学能力");

    private static Map<String, String> examDims(String stage, String passed, String intensity, String diagnosis) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("stage", stage);
        m.put("examScope", "笔试");
        if (passed != null) {
            m.put("passedSubjects", passed);
        }
        m.put("intensity", intensity);
        m.put("moduleDiagnosis", diagnosis);
        return m;
    }

    private static Spec exam(String code, String title, List<String> subjects, int days, String hours,
                             String level, Map<String, String> dims) {
        return new Spec(code, "EXAM", title, subjects, days, hours, level, dims);
    }

    private static Spec skill(String code, String title, List<String> entries, int days, String hours,
                              String level, String frequency) {
        return new Spec(code, "SKILL", title, entries, days, hours, level, Map.of("practiceFrequency", frequency));
    }

    /** 第四波：四六级（v2 维度：分数档 + 历史成绩），科目固定三模块 */
    private static Spec cet(String code, String title, String intensity, String history,
                            int days, String hours, String level) {
        Map<String, String> dims = new LinkedHashMap<>();
        dims.put("intensity", intensity);
        dims.put("history", history);
        return new Spec(code, "EXAM", title, List.of("听力", "阅读", "写作与翻译"), days, hours, level, dims);
    }

    /** 第五波：考研（五维度：目标强度 / 数学卷种 / 英语卷种 / 专业课类型 / 备考轮次） */
    private static Spec postgrad(String code, String title, List<String> subjects, String intensity,
                                 String mathType, String engType, String majorType, String attempt,
                                 int days, String hours, String level) {
        Map<String, String> dims = new LinkedHashMap<>();
        dims.put("intensity", intensity);
        dims.put("mathType", mathType);
        dims.put("engType", engType);
        dims.put("majorType", majorType);
        dims.put("attempt", attempt);
        return new Spec(code, "EXAM", title, subjects, days, hours, level, dims);
    }

    private static List<Spec> specs() {
        return List.of(
                exam("E1", "教资幼儿园笔试", KG, 14, "5", "ZERO",
                        examDims("幼儿园", null, "全过", ALL_WEAK)),
                exam("E2", "教资幼儿园笔试", KG, 45, "10", "BASIC",
                        examDims("幼儿园", null, "分科求稳", MIXED)),
                exam("E3", "教资幼儿园笔试（已过科目一）", List.of("保教知识与能力"), 90, "20", "INTERMEDIATE",
                        examDims("幼儿园", "科目一 综合素质", "全过", MOSTLY_GOOD)),
                exam("E4", "教资小学笔试", PRIMARY, 30, "7", "ZERO",
                        examDims("小学", null, "全过", ALL_WEAK)),
                exam("E5", "教资小学笔试（保底综合素质）", PRIMARY, 60, "12", "BASIC",
                        examDims("小学", null, "保底:综合素质", MIXED)),
                exam("E6", "教资小学笔试（已过科目二）", List.of("综合素质"), 120, "25", "INTERMEDIATE",
                        examDims("小学", "科目二 教育教学知识与能力", "全过", ALL_GOOD)),
                exam("E7", "教资小学笔试（已过科目一）", List.of("教育教学知识与能力"), 75, "8", "BASIC",
                        examDims("小学", "科目一 综合素质", "分科求稳", MIXED)),
                exam("E8", "教资初中笔试", MIDDLE, 60, "10", "ZERO",
                        examDims("初中", null, "全过", ALL_WEAK)),
                exam("E9", "教资初中笔试（已过科目三，保底两科）", List.of("综合素质", "教育知识与能力"), 90, "15", "BASIC",
                        examDims("初中", "科目三 学科知识与教学能力", "保底:综合素质、教育知识与能力", MIXED)),
                exam("E10", "教资初中笔试（已过科目一二）", List.of("学科知识与教学能力"), 150, "30", "INTERMEDIATE",
                        examDims("初中", "科目一 综合素质、科目二 教育知识与能力", "全过", MOSTLY_GOOD)),
                exam("E11", "教资初中笔试", MIDDLE, 45, "35", "BASIC",
                        examDims("初中", null, "分科求稳", MIXED)),
                exam("E12", "教资高中笔试", MIDDLE, 180, "20", "ZERO",
                        examDims("高中", null, "全过", ALL_WEAK)),
                exam("E13", "教资高中笔试（已过科目一，保底两科）", List.of("教育知识与能力", "学科知识与教学能力"), 60, "10", "BASIC",
                        examDims("高中", "科目一 综合素质", "保底:教育知识与能力、学科知识与教学能力", MIXED)),
                exam("E14", "教资高中笔试（已过科目二）", List.of("综合素质", "学科知识与教学能力"), 90, "15", "INTERMEDIATE",
                        examDims("高中", "科目二 教育知识与能力", "分科求稳", MOSTLY_GOOD)),
                exam("E15", "教资高中笔试", MIDDLE, 30, "5", "ZERO",
                        examDims("高中", null, "全过", ALL_GOOD)),

                skill("S1", "吉他入门", List.of("吉他"), 30, "7", "ZERO", "每日"),
                skill("S2", "钢琴基础", List.of("钢琴"), 60, "10", "BASIC", "每日"),
                skill("S3", "Python 编程入门", List.of("Python"), 90, "15", "ZERO", "每日"),
                skill("S4", "素描进阶", List.of("素描"), 45, "5", "INTERMEDIATE", "每日"),
                skill("S5", "书法练习", List.of("书法"), 120, "8", "BASIC", "每日"),
                skill("S6", "声乐基础", List.of("声乐"), 60, "10", "ZERO", "隔日"),
                skill("S7", "爵士舞入门", List.of("爵士舞"), 90, "12", "BASIC", "隔日"),
                skill("S8", "Java 后端进阶", List.of("Java"), 150, "20", "INTERMEDIATE", "隔日"),
                skill("S9", "游泳入门", List.of("游泳"), 30, "6", "ZERO", "隔日"),
                skill("S10", "摄影构图", List.of("摄影"), 75, "15", "BASIC", "隔日"),
                skill("S11", "烘焙入门", List.of("烘焙"), 45, "5", "ZERO", "周末集中"),
                skill("S12", "英语口语提升", List.of("英语口语"), 90, "10", "BASIC", "周末集中"),
                skill("S13", "视频剪辑进阶", List.of("视频剪辑"), 120, "15", "INTERMEDIATE", "周末集中"),
                skill("S14", "滑板入门", List.of("滑板"), 60, "8", "ZERO", "周末集中"),
                skill("S15", "水彩画练习", List.of("水彩"), 180, "20", "BASIC", "周末集中"),

                // 第四波追加：四六级 ×4（C1/C2 四级、C3/C4 六级；C4 为 550+ 且 30 天，用于触发 SCORE_TARGET_RISKY）
                cet("C1", "四级 425 险过", "425 险过", "没考过", 45, "8", "ZERO"),
                cet("C2", "四级 550+ 冲高分", "550+ 冲高分", "425~499", 90, "12", "BASIC"),
                cet("C3", "六级 500 稳妥", "500 稳妥", "500~549", 60, "10", "BASIC"),
                cet("C4", "六级 550+ 冲高分（短期）", "550+ 冲高分", "550+", 30, "6", "INTERMEDIATE"),

                // 第五波追加：考研 ×3（K1 数学一+英一+统考 408；K2 不考数学+英二+自命题；K3 二战=冲复试线）
                postgrad("K1", "考研 408（数学一/英一/统考）", List.of("政治", "英语", "数学", "专业课"),
                        "冲复试线", "数学一", "英语一", "统考", "首战", 120, "20", "BASIC"),
                postgrad("K2", "考研 自命题（不考数学/英二）", List.of("政治", "英语", "专业课"),
                        "稳过国家线", "不考数学", "英语二", "自命题", "首战", 90, "15", "ZERO"),
                postgrad("K3", "考研 二战（数学三/英二/自命题）", List.of("政治", "英语", "数学", "专业课"),
                        "冲复试线", "数学三", "英语二", "自命题", "二战及以上", 60, "25", "BASIC"));
    }
}
