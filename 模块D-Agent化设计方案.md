# 模块 D「学习计划生成 Agent」设计方案（两版）

> 版本 v1.0 · 2026-10-31 · 状态：**待确认，未动任何代码**
> 方案 A：基于现有表单版模块 D 的「评估-修正循环 Agent」（Evaluator-Optimizer），可直接运行
> 方案 B：依《模块D-对话式智能体创建-需求与设计口径.md》的对话式智能体（状态机 + 三个受控 LLM 参与点）
> 设计依据：agent-craft 模式库（架构模式判定表 / 工具设计 / 错误矩阵）+ 现有代码实测（2026-10-31 全量阅读）

---

## 0. 先回答一个问题：这里需要多"自主"的 Agent？

按模式判定表的口诀——**控制流能不能用 if/else 穷举？**

| 环节 | 分支能否穷举 | 结论 |
|---|---|---|
| 生成学习计划（固定输入四元组 → 固定输出意图层 JSON） | 能 | 不需要自主循环，**但需要"生成→评估→修正"闭环**（有明确质量标准 → Evaluator-Optimizer 模式成立） |
| 对话收集意图（问什么、何时追问、何时确认） | 能——阶段顺序是固定的 | 不需要 LLM 接管控制流，**确定性状态机 + 受控 LLM 参与点**（口径文档 §4 原则） |
| 排程/下发/重排 | 能 | 已定为确定性代码，不进本设计 |

**结论**：两版方案都不是"自主循环 Agent"（Think-Act-Observe 自由循环），这是**刻意工程决策**：可靠性、可测试、成本可控、答辩可解释。论文口径见 §4。方案 A 是 Evaluator-Optimizer 有界循环；方案 B 是状态机编排（Orchestration by state machine）。

两方案共享同一个生成核心（方案 A 的 AgentLoop 就是方案 B 的 LLM 参与点③），**A 是 B 的前置**。

---

## 1. 方案 A：评估-修正循环 Agent（基于现状，+1.5 人天）

### A1. 目标与成功指标（五要素）

| 项 | 内容 |
|---|---|
| 目标 | 把现有"单次生成 + 静态修正"升级为"生成 → 规则评估 → 带反馈重新生成"的有界循环；顺手修复超时实锤 bug |
| 输入/输出 | 输入不变（表单四元组）；输出不变（PlanSuggestion 意图层） |
| 成功指标 | ① 六项校验零修正的"收敛率"≥80%（30 用例统计自 llm_call_log）；② 生成总耗时 P95 ≤ 60s；③ RULE 模式离线全链路不回归（16 旧单测全过） |
| 约束 | LLM 循环上限 2 轮（含初稿）；墙钟 60s；llm_call_log 逐轮留痕；前端零改动 |
| 风险 | 多轮调用费用 ×2（单次 ≈4k tokens，30 用例两轮全开 ≈2 元，可接受）；DeepSeek 余额未解决则实验延期，功能本身用 RULE 冒烟 |

### A2. 现状与差距（实测代码）

现状链路（已落地）：`POST /api/plans` → `StudyPlanService.create` → `@Async PlanGenerateService.generateAsync` → `LlmPlanGenerator.generate(ctx)`（内含 L1 解析重试）→ `PlanRuleValidator.validate`（L2 六项校验，**只修正不反馈**）→ `PlanTreeService.replaceTree` → DRAFT。

差距：
1. L2 的评估结果（corrections）**没有回流给 LLM**——校验器发现了问题，却只默默修掉，LLM 失去了自我修正机会。这是"单次调用 + 后处理"，不是闭环。
2. `application.yml` 的 `async-timeout-seconds: 60` **没有任何代码读取**（全仓 grep 仅 yml 一处）；`LlmClientConfig` 用 `SimpleClientHttpRequestFactory`，readTimeout 是"相邻 socket 读间隔"语义，防不住滴流长输出（上次 899s 长挂的直接原因）。
3. `llm_call_log` 无轮次字段，循环无法留痕，实验无分母。

### A3. 架构

```
PlanGenerateService.generateAsync（@Async，不变）
  └→ PlanAgentLoop.run(plan)                        ← 新增核心
       for round in 1..maxRounds(默认2):
         [deadline 检查：墙钟 60s]
         ① GENERATE  planGenerator.generate(ctx, feedback, round)   ← LlmPlanGenerator：feedback 追加到 prompt 末尾
                      （内含 L1：解析失败带错误重试 ×2，机制不变）
         ② EVALUATE  PlanRuleValidator.validate(raw, ctx)           ← 确定性评估者，输出具体修正意见
         ③ 判定     corrections 为空 → 收敛 break；否则 feedback = toFeedback(vr) 进入下一轮
       未收敛（轮次用尽）→ 取最后一轮 L2 修正后的结果（= 现状行为，硬伤已被校验器兜住）
  └→ L3 降级（不变）：LLM 链路异常 → RulePlanGenerator 兜底，generator=RULE 留痕
  └→ PlanTreeService.replaceTree → DRAFT → study_plan.agent_rounds 留痕实际轮次
```

LLM 的参与被限制在"接受反馈、重出全量 JSON"这一件事上；评估者（规则引擎）、循环控制（轮数/墙钟）、终止（收敛/上限/降级）全部是确定性代码——**有界自主，四件套齐全**（max_rounds、墙钟、token 上限、L3 人工确认接管点本就存在）。

### A4. 数据与配置增量（db/schema_agent_loop.sql，可重复执行）

```sql
USE time_planner;
ALTER TABLE `llm_call_log`
    ADD COLUMN IF NOT EXISTS `round` TINYINT NOT NULL DEFAULT 0
    COMMENT 'Agent 循环轮次（1 起；0=非循环调用，如 REPLAN/实验）' AFTER `retry_count`;
ALTER TABLE `study_plan`
    ADD COLUMN IF NOT EXISTS `agent_rounds` TINYINT NULL
    COMMENT '实际生成轮次（收敛轮号；1=一次达标）' AFTER `generator`;
```

> MySQL 8.0 不支持 `ADD COLUMN IF NOT EXISTS`——按项目习惯写成"先查 information_schema 再 ALTER"的幂等脚本，或直接执行一次（列已存在会报错但无害，验收时人工确认）。**[待实现时定]**

```yaml
# application.yml 增量（timeplanner.plan 下）
timeplanner:
  plan:
    agent:
      max-rounds: 2            # 生成-评估-修正循环上限（含初稿；1 = 关闭循环回到现状）
      wall-clock-seconds: 60   # 整次生成墙钟（接替一直没人读的 async-timeout-seconds，后者删除）
```

### A5. 核心代码骨架（签名与现有代码逐一对齐，可直接落）

**① `PlanGenerator` 接口加 default 方法**（RulePlanGenerator 零改动）：

```java
public interface PlanGenerator {
    String name();
    PlanSuggestion generate(PlanContext ctx);

    /** Agent 循环入口：feedback 为上一轮评估意见（首轮为 null） */
    default PlanSuggestion generate(PlanContext ctx, String feedback) {
        return generate(ctx);
    }
}
```

**② `LlmPlanGenerator` 实现 feedback 版**（在现有 generate 基础上加约 10 行）：

```java
@Override
public PlanSuggestion generate(PlanContext ctx, String feedback) {
    // ...现有：loadActive → render → BeanOutputConverter → fullPrompt
    if (feedback != null && !feedback.isBlank()) {
        fullPrompt = fullPrompt + "\n\n" + feedback;
    }
    // ...现有：L1 解析重试循环原样保留；logService.record 增加重载带 round 参数
}
```

**③ `PlanRuleValidator` 加反馈生成**（纯新增方法，校验逻辑零改动）：

```java
/** 把评估结果转成给 LLM 的具体修正指令（评估者必须给可执行的修改意见，不能只说"不够好"） */
public String toFeedback(ValidationResult vr, int round, int maxRounds) {
    if (vr.corrections().isEmpty()) return null;
    StringBuilder sb = new StringBuilder("你上一版计划经规则引擎校验存在以下问题（第 ")
            .append(round).append("/").append(maxRounds).append(" 轮），请逐条修正后重新输出完整 JSON：");
    vr.corrections().forEach(c -> sb.append("\n- ").append(c));
    if (!vr.warnings().isEmpty()) {
        sb.append("\n另外：").append(String.join("；", vr.warnings()));
    }
    return sb.toString();
}
```

**④ 新增 `PlanAgentLoop`**（com.timeplanner.plan.service，约 60 行）：

```java
@Service
public class PlanAgentLoop {

    private final PlanGenerator planGenerator;          // LLM(@Primary) 或 RULE
    private final PlanRuleValidator validator;

    @Value("${timeplanner.plan.agent.max-rounds:2}") int maxRounds;
    @Value("${timeplanner.plan.agent.wall-clock-seconds:60}") int wallClockSeconds;

    public record LoopResult(PlanSuggestion suggestion, PlanRuleValidator.ValidationResult validation,
                             int rounds, boolean converged) {}

    /** 有界生成-评估-修正循环。LLM 调用异常直接抛出，由 PlanGenerateService 走 L3 降级（不变） */
    public LoopResult run(StudyPlan plan) {
        PlanContext ctx = PlanContext.from(plan);
        long deadline = System.currentTimeMillis() + wallClockSeconds * 1000L;
        String feedback = null;
        PlanRuleValidator.ValidationResult vr = null;
        int round = 0;
        for (round = 1; round <= maxRounds; round++) {
            if (System.currentTimeMillis() >= deadline) break;              // 墙钟四件套之一
            PlanSuggestion raw = planGenerator.generate(ctx, feedback);     // RULE 模式下 feedback 被忽略
            vr = validator.validate(raw, ctx);
            if (vr.corrections().isEmpty()) { break; }                      // 收敛
            feedback = validator.toFeedback(vr, round, maxRounds);
        }
        if (vr == null) throw new IllegalStateException("AgentLoop 未执行任何轮次");
        // 未收敛：取最后一轮"L2 修正后"的结果——即现状行为，六项硬伤已被校验器兜住
        return new LoopResult(vr.suggestion(), vr, Math.max(1, round), vr.corrections().isEmpty());
    }
}
```

**⑤ `PlanGenerateService` 改 3 处**：`planGenerator.generate(ctx)` → `loop.run(plan)`；DRAFT 落库时 `upd.setAgentRounds(result.rounds())`；日志带 converged。

**⑥ `LlmClientConfig` 超时修复**（滴流坑，独立于 Agent 也可先做）：

```java
// JDK HttpClient 的 HttpRequest.timeout 是"整请求墙钟"语义（SimpleClientHttpRequestFactory
// 的 readTimeout 只管相邻读间隔，防不住滴流——899s 长挂根因）。
// [待核实：Spring 6.1 JdkClientHttpRequestFactory.setReadTimeout 是否映射为整请求墙钟，落地时用 5 分钟实验验证]
@Bean
public RestClient.Builder llmRestClientBuilder() {
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
    factory.setReadTimeout(Duration.ofSeconds(45));   // 单次调用墙钟；循环墙钟 60s 由 PlanAgentLoop 兜
    return RestClient.builder().requestFactory(factory);
}
```

配合 `max_tokens`（DeepSeek 端生成意图层 JSON 用 2048 足够，配置进 `spring.ai.openai.chat.options`）——**三道防线：请求墙钟 45s → 循环墙钟 60s → max_tokens 2048**。

### A5.5 P0 追加修复项（2026-10-31 全仓审计补充，均为独立小修，随方案 A 一并落地）

**⑦ `replaceTree` gap 锁死锁（id=59 FAILED 根因）**：现按二级索引范围删（`plan_id+version`），RR 隔离下对不存在行加 next-key 锁，两个相邻 plan_id 并发落树时区间重叠 → 死锁牺牲后者 → FAILED。修法（`PlanTreeService` 改两处 delete）：

```java
// 先按主键收集再按主键删：0 行时零锁，消灭 gap 锁冲突面
List<Long> phaseIds = phaseMapper.selectList(new QueryWrapper<PlanPhase>()
        .select("id").eq("plan_id", planId).eq("version", version))
        .stream().map(PlanPhase::getId).toList();
if (!phaseIds.isEmpty()) { phaseMapper.deleteBatchIds(phaseIds); }
List<Long> taskIds = taskMapper.selectList(new QueryWrapper<PlanTask>()
        .select("id").eq("plan_id", planId).eq("version", version))
        .stream().map(PlanTask::getId).toList();
if (!taskIds.isEmpty()) { taskMapper.deleteBatchIds(taskIds); }
```

**⑧ L1 错误分类修正**：现注释"调用失败重试无意义"一刀切。应分流——401/402/模型不存在 → 立即 L3；429/超时/IO 抖动 → 退避 1s 重试 1 次再 L3（否则浪费可救调用，且压低"重试后成功率"指标）。

**⑨ 失败调用 usage 留痕**：12 条 899s 长挂 DeepSeek 已计费但 `llm_call_log` usage=null → 成本指标少算近半。调用失败路径从异常/响应体尽量抽 usage 记录；`markFailed` 单独记真实失败原因（RULE_FALLBACK 的 error_msg 只反映 LLM 失败，不反映落树失败，排障误导）。

**⑩ prompt 任务数上限**：实测 budget 大时模型产 80~190 任务巨型 JSON，completion 均 11k tokens 且约一半是 JSON 外冗余。EXAM/SKILL 模板各加一条领域约束："任务总数不超过 60，单阶段不超过 20"（模板入库 v2，is_active 切换）；`max_tokens` 先压任务数再设 8192 保险丝（不能设 4096，正常大计划实测需 ~19k，压任务数后 8192 够，以重跑实测校准）。

### A6. 文件级改动清单（确认后执行；提交按"纯新增/接入点修改"分仓）

| 类型 | 文件 | 改动 |
|---|---|---|
| **纯新增** | `plan/service/PlanAgentLoop.java` | 循环核心（§A5-④） |
| **纯新增** | `db/schema_agent_loop.sql` | 两条 ALTER + 幂等处理 |
| **纯新增** | `test/.../PlanAgentLoopTest.java` | 单测（§A7） |
| 接入点修改 | `plan/generator/PlanGenerator.java` | 加 default `generate(ctx, feedback)` |
| 接入点修改 | `plan/generator/LlmPlanGenerator.java` | feedback 追加 + record 带 round |
| 接入点修改 | `plan/service/PlanRuleValidator.java` | 新增 `toFeedback()`（校验逻辑不动） |
| 接入点修改 | `plan/service/PlanGenerateService.java` | 调 loop、落 agent_rounds |
| 接入点修改 | `plan/service/LlmCallLogService.java` | record 加 round 重载 |
| 接入点修改 | `plan/entity/LlmCallLog.java`、`StudyPlan.java` | 各加 1 字段 |
| 接入点修改 | `config/LlmClientConfig.java` | 换 JdkClientHttpRequestFactory |
| 接入点修改 | `application.yml` | agent 配置；删无主的 async-timeout-seconds |
| 接入点修改（P0 追加） | `plan/service/PlanTreeService.java` | 主键收集后再删（§A5.5-⑦） |
| 接入点修改（P0 追加） | `plan/generator/LlmPlanGenerator.java` | L1 错误分类分流（§A5.5-⑧） |
| 接入点修改（P0 追加） | `plan/service/LlmCallLogService.java` | 失败 usage 抽取 + markFailed 真实原因留痕（§A5.5-⑨） |
| 接入点修改（P0 追加） | `db/schema_module_d.sql` 种子 | EXAM/SKILL 模板加任务数上限条款 v2（§A5.5-⑩） |
| 不改 | 前端全部、AuthController/JwtUtil/RBAC 等红线文件 | 零改动 |

### A7. 运行与验收

**跑起来（离线冒烟，不需要 API key）**：
```
1. 执行 db/schema_agent_chat.sql 前先跑 schema_agent_loop.sql（两条 ALTER）
2. timeplanner.plan.generator 保持 rule → mvn test（RulePlanGenerator 走 default 委托，循环退化为单轮）
3. 启动后端 + 前端，新建计划 → DRAFT（行为与现状一致，agent_rounds=1）
```

**LLM 模式验证**（需要 DEEPSEEK_API_KEY 且余额已解决）：
```
set timeplanner.plan.generator=llm → 新建计划 → 观察日志"[PlanGenerate] ... 轮次/收敛"
```

**验收 SQL（llm_call_log 是一切指标的分母）**：
```sql
-- 收敛率：第一轮零修正的比例
SELECT round, COUNT(*) AS calls, SUM(parse_success = 1) AS parse_ok,
       SUM(final_source = 'LLM') AS clean_llm
FROM llm_call_log WHERE scene IN ('EXAM','SKILL') GROUP BY round;
-- 轮次分布
SELECT agent_rounds, COUNT(*) FROM study_plan WHERE deleted = 0 GROUP BY agent_rounds;
```

**单测（fake generator，不需要网络）**：
```java
// PlanAgentLoopTest
// T1 超预算输入：第 1 轮 Σest 超 budget → feedback 非空且含"缩放"字样 → 第 2 轮 fake 返回合规版 → converged=true, rounds=2
// T2 一次达标：rounds=1, converged=true
// T3 maxRounds=1：退化为现状单轮行为
// T4 墙钟 wallClockSeconds=0：直接跳出循环不调 generator（mock 验证零调用）
```

**DoD**：16 旧单测 + 新增 4 条全过；V2/V5 用例不回归；RULE 模式离线闭环可跑。

### A8. 工期：**2 人天**（AgentLoop 1.5 + P0 追加修复 0.5）

---

## 2. 方案 B：对话式智能体（口径文档版，分 B1/B2 两期）

### B1（本期）：对话壳（状态机 + 3 参与点，无 PDF 解析），+4 人天

#### B1.1 会话状态机（口径文档 §4，逐阶段落地）

```
IDLE → GOAL_TYPE → GOAL_DETAIL → SUBJECT_INFER → SUBJECT_CONFIRM →
ASSESS（多轮） → HABIT → MATERIAL（默认跳过，B1 为纯文本粘贴大纲） →
OUTLINE_CONFIRM → GENERATING（复用方案 A 的 AgentLoop = 参与点③） → DRAFT
```

| 阶段 | 谁说话 | 推进方式 | LLM 参与点 |
|---|---|---|---|
| GOAL_TYPE | 状态机模板话术（四选项） | 用户点选/回复 | — |
| GOAL_DETAIL（院校+专业 等） | 模板追问 | LLM 抽取槽位 | **②** |
| SUBJECT_INFER | 模板 + 推断结果 | LLM 推断科目，**用户确认** | **①** |
| SUBJECT_CONFIRM | 模板（多选框） | 用户增删改 | — |
| ASSESS（跨考/四六级/基础） | 模板逐问 | LLM 抽取 | **②** |
| HABIT（每周可投入） | 模板 | LLM 抽取（解析"每天 2 小时"类自然语） | **②** |
| MATERIAL | 模板（可跳过） | B1 = 粘贴大纲文本；B2 = PDF 上传解析 | B2 才有 |
| OUTLINE_CONFIRM | 模板展示章节树 | 用户确认/修改 | — |
| GENERATING → DRAFT | 复用方案 A 全链 | — | **③** |

**关键口径（比口径文档更收紧一格）**：LLM 只做"理解"（抽槽位、推科目），**不做"表达"**——agent 的每句回复都是状态机里的固定模板。理由：话术零幻觉、可单测、省 token、答辩口径更干净（"对话体验来自工程层，理解能力来自模型"）。LLM 自由文本回复留作 backlog。

#### B1.2 三个 LLM 参与点的输出契约（BeanOutputConverter，同方案 A 手法）

```java
// 参与点①：科目推断（输入：目标类型+院校+专业+粘贴的大纲文本）
public record SubjectInference(List<String> subjects, String basis) {}
// 参与点②：槽位抽取（输入：当前阶段 + 期望字段说明 + 用户消息；输出：值 or 需追问）
public record SlotExtraction(String value, boolean needClarify, String clarification) {}
// 参与点③：计划生成 = 复用 EXAM_PLAN/SKILL_PLAN + PlanAgentLoop（方案 A），零新增
```

参与点①②提示词入库（`prompt_template`，scene=CHAT，永不硬编码红线）：

```
CHAT_SUBJECT_INFER v1：
你是备考信息顾问。根据以下信息推断该目标需要备考的科目列表。
- 目标类型：{goalType}
- 目标详情：{goalDetail}
- 用户补充：{userInput}
仅输出推断科目（如 ["政治","英语二","333教育综合","数学专业课"]）与一句话依据。
自命题科目不确定时宁少勿多，用户可后续增删。

CHAT_SLOT_EXTRACT v1：
你是表单信息抽取器。当前正在收集字段：{fieldName}（{fieldDesc}）。
用户回复："{userMessage}"。
若回复包含该字段的值，抽取为规范文本；若缺失/含糊/与字段无关，needClarify=true 并给一句追问。
```

#### B1.3 数据增量（db/schema_plan_chat.sql，3 张表按口径文档 §5，B2 的 plan_material 也一并建表、B1 不用）

```sql
USE time_planner;
CREATE TABLE IF NOT EXISTS `plan_chat_session` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '会话ID',
    `user_id`     BIGINT      NOT NULL COMMENT '所属用户',
    `stage`       VARCHAR(30) NOT NULL DEFAULT 'IDLE' COMMENT '状态机阶段',
    `slots`       JSON        NULL COMMENT '已收集槽位（目标类型/院校/专业/科目/基础/每周小时等）',
    `plan_id`     BIGINT      NULL COMMENT '生成的计划ID',
    `status`      VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/GENERATING/DEGRADED/CLOSED',
    `msg_count`   INT         NOT NULL DEFAULT 0 COMMENT '已用轮次（上限30）',
    `created_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`), KEY `idx_user` (`user_id`)
) ENGINE = InnoDB COMMENT = '计划创建对话会话表';

CREATE TABLE IF NOT EXISTS `plan_chat_message` (
    `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '消息ID',
    `session_id` BIGINT       NOT NULL COMMENT '所属会话',
    `role`       VARCHAR(10)  NOT NULL COMMENT 'USER/AGENT',
    `content`    VARCHAR(2000) NOT NULL COMMENT '消息正文',
    `stage`      VARCHAR(30)  NULL COMMENT '发出时所处阶段',
    `meta`       JSON         NULL COMMENT '结构化元数据（如科目候选/待确认选项/抽取结果）',
    `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`), KEY `idx_session` (`session_id`)
) ENGINE = InnoDB COMMENT = '计划创建对话消息表';

CREATE TABLE IF NOT EXISTS `plan_material` (   -- B2 使用；B1 建表不写入
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`       BIGINT       NOT NULL COMMENT '所属用户（文件按 user_id 目录隔离）',
    `session_id`    BIGINT       NULL COMMENT '关联会话',
    `subject`       VARCHAR(50)  NOT NULL COMMENT '所属科目',
    `file_name`     VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `file_path`     VARCHAR(500) NOT NULL COMMENT '磁盘路径（仅PDF，≤50MB）',
    `parse_status`  VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARSED/FAILED/SKIPPED',
    `outline`       JSON         NULL COMMENT '提取的章节大纲',
    `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`), KEY `idx_user` (`user_id`)
) ENGINE = InnoDB COMMENT = '教材材料表';
```

#### B1.4 API（全部挂 plan:create / plan:view，不新增权限码）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/plan-chat/sessions` | 创建会话，返回 sessionId + 第一问 |
| GET | `/api/plan-chat/sessions/{id}` | 断线重连：消息历史 + 阶段 + 槽位 |
| POST | `/api/plan-chat/sessions/{id}/messages` | 同步轮次（普通请求-响应，非流式）：返回 {reply, stage, slots, confirm?} |
| POST | `/api/plan-chat/sessions/{id}/confirm` | 结构化确认（科目多选、大纲确认） |
| POST | `/api/plan-chat/sessions/{id}/generate` | 汇总槽位 → 建 study_plan → 复用方案 A 生成（GENERATING，前端跳现有 GeneratingPanel） |
| DELETE | `/api/plan-chat/sessions/{id}` | 关闭会话（CLOSED，不删数据） |

#### B1.5 超时 / 重试 / 降级矩阵（每轮调用照记 llm_call_log，scene=CHAT_INFER/CHAT_EXTRACT）

| 节点 | 失败场景 | 分类 | 处理 | 降级 | 
|---|---|---|---|---|
| 参与点①② | 超时（单次 8s）/解析失败 | 可重试 | 带错误重试 1 次 | 再失败 → 模板话术让用户**手填**（科目让用户直接输入，槽位退化为表单式追问）——会话不中断 |
| 参与点② | 用户答非所问 | 正常分支 | needClarify=true | 模板追问（不算失败） |
| LLM 全局不可用 | 连续 2 轮降级 | 需人工 | session.status=DEGRADED | 提示 + 跳转 GoalFormStep 精简表单（**表单兜底通道，口径文档已定**） |
| 循环控制 | msg_count ≥ 30 | 终止 | 强制进入 generate | 复用方案 A |
| 会话 | 并发同 user 多 session | — | 允许（上限 3 个 OPEN，超出提示先关闭） | — |

**脱敏红线（V9 延伸）**：送 LLM 的内容仅为当前轮用户消息 + 期望字段说明 + 槽位摘要，**不含 userId/username**；消息表落库原文（属用户自己数据）；llm_call_log.raw_response 照旧截断 2000 字。

#### B1.6 前端（纯新增 + 3 个接入点）

- 新增 `views/plan/PlanChatView.vue`：消息气泡流 + 输入框 + 阶段进度条（el-steps）+ 科目确认多选组（读 meta.options）+ "跳过教材""直接生成"按钮；生成后跳现有 `GeneratingPanel`/`PlanPreviewStep`（**方案 A/B 共用 DRAFT 之后的全部前端**）。
- 新增 `api/planChat.js`。
- 接入点（白名单内）：`router/index.js` 加 `/plan-chat`（meta.permission=plan:create）、`MainLayout.vue` 菜单加"对话创建"、`StudyPlanView.vue` 列表头部加入口按钮。

### B2（增项，可砍）：PDFBox 教材解析，+2.5 人天

pom 加 `org.apache.pdfbox:pdfbox`（版本落地时定）；上传接口（仅 PDF ≤50MB，按 user_id 目录隔离）→ 书签目录优先 → 无书签正则匹配章节标题 → 失败该科 SKIPPED 用 LLM 通用大纲（plan_material.parse_status 留痕）。**建议放 W13 之后视缓冲决定**，砍掉不影响口径文档主线（粘贴大纲文本已覆盖该能力）。

### B 方案文件级清单（B1）

| 类型 | 内容 |
|---|---|
| **纯新增（约 16 文件）** | `plan/chat/` 包：ChatSessionController、PlanChatService、PlanChatStateMachine、StageHandler 接口 + 8 个阶段处理器、SlotExtractor/SubjectInfer 两个 LLM 参与点类、entity×2（Session/Message）+ mapper×2、dto×5；`db/schema_plan_chat.sql`；前端 PlanChatView.vue + api/planChat.js；单测 StateMachineTest + SlotExtractorTest（fake ChatClient） |
| 接入点修改 | router/index.js、MainLayout.vue、StudyPlanView.vue（各 1-3 行）、application.yml（chat 超时配置） |
| 不改 | 方案 A 全部产物之外的红线文件、GoalFormStep（保留为降级兜底通道） |

---

## 3. 两方案关系与推荐执行顺序

```
方案 A（1.5 天）──────────┐
   AgentLoop = 参与点③      ├──→ 方案 B1（4 天）对话壳 ──→ B2（2.5 天，可砍）
   超时修复（A 内含）        │
                          └──→ 模块 E（论文灵魂，死守）
```

**推荐**：A → 模块 E → B1 →（视缓冲）B2。理由：A 只花 1.5 天就把"生成"这个共享核心升级到位且修掉实锤 bug；E 是唯一死守项；B1 的对话壳建立在 A/E 都稳的地基上。**若你更看重开题原文的"智能体"演示效果，也可 A → B1 → E，代价是 E 往后压约 1 周且 W13 缓冲变薄。**

## 4. 论文口径（怎么称呼这个 Agent，答辩防抓）

- 不称"自主智能体/ReAct Agent"，称**"面向可靠性的受限生成智能体（bounded agent）"**：
  - A = Evaluator-Optimizer 模式的自修正循环（生成-评估-反馈-修正），评估者是可单测的确定性规则引擎；
  - B = 确定性状态机编排的多轮意图收集，LLM 仅在三个受控参与点出现（理解槽位/推断科目/生成意图层），永不接管控制流。
- 这与既有"四层人机协同"创新点是同一哲学的延伸：**自主性被刻意限制换取可验证性**——每一轮都有 llm_call_log 留痕、每一处失败都有降级去处。
- 实验增量：A 的收敛率（单轮 vs 带反馈两轮）本身就是比 S1–S4 更有"Agent 味"的对比维度，用 `llm_call_log.round` 直接统计，成本几乎为零。

## 5. 红线与决策一致性自查

- 提示词全部入库（①② 新 scene=CHAT 模板 + 现有 EXAM/SKILL 模板）✓
- LLM 不产出日期/不接管控制流 ✓（A 的循环控制、B 的状态机全是确定性代码）
- 降级：A 沿用 L3 RULE；B 每个参与点都有去处，LLM 全废 → 表单兜底 ✓
- 脱敏 V9：A 沿用 PlanContext；B 上下文不含用户标识 ✓
- 权限码复用 plan:create/view/edit，不新增 ✓
- 工程边界：新代码全进 `com.timeplanner.plan.*`（chat 子包）；接入点白名单内（router/MainLayout/StudyPlanView/application.yml/db 新增）；认证 RBAC 红线文件零触碰 ✓
- 幂等：chat message 只追加不改写；generate 复用"先建 study_plan 再异步"的现有幂等路径 ✓

---

**待你确认**：① 选哪个方案（A / A+B1 / A+B1+B2）；② 执行顺序（A→E→B 还是 A→B→E）；③ B2 PDF 解析砍不砍；④ A 的 max-rounds 默认 2 是否接受（可 1=关闭循环）。确认后我按 §A6/§B1 清单出代码，提交按"纯新增/接入点"分开。
