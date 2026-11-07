# 模块 D 运行机制与审计分析

> 整合：模块 D 运行流程 / 离线 vs 在线对比 / 提示词工程 / 数据审计发现
> 数据来源：`llm_call_log`、`plan_*` 表实测样本（id=10 LLM、id=38 RULE）
> 状态：已核实事实标注 ✅，待核实项标注 ⚠️

---

## 一、模块 D 运行机制

### 1.1 整体调用链

```
前端 POST /plan/generate
  └─ PlanGenerateService.generateAsync(planId)   [@Async("planExecutor")]
       ├─ 加载 PlanContext（目标/科目/天数/预算/基础）
       ├─ planGenerator.generate(ctx)             [L1: 解析重试]
       │    ├─ PromptTemplateService.loadActive(scene)  取模板
       │    ├─ render(template, ctx.toMap())           替换占位符
       │    ├─ + BeanOutputConverter.getFormat()       拼 JSON Schema
       │    ├─ chatClient.prompt().user(prompt).call() 调 LLM
       │    └─ converter.convert(content)         解析失败则 self-correct 重试
       ├─ planValidator.validate(suggestion, ctx)  [L2: 校验+缩放]
       ├─ planTreeService.replaceTree(planId, v, suggestion)  [持久化]
       └─ 异常 → markFailed / 降级 RULE              [L3: 降级]
```

### 1.2 三层防线

| 层 | 位置 | 职责 | 触发条件 |
|---|---|---|---|
| **L1 解析重试** | `LlmPlanGenerator` | `BeanOutputConverter` 解析失败时，把错误信息拼回 prompt 让模型自我修正 | 输出非合法 JSON / 字段缺失 |
| **L2 校验缩放** | `PlanValidator` | 校验 priority 取值、estMinutes 范围、Σest≤budget；超限则等比缩放 | 字段非法 / 总量超预算 |
| **L3 降级** | `PlanGenerateService` | 调用层异常（网络/402/超时）或 L1 重试耗尽 → 切换 `RulePlanGenerator` | 调用失败 / 解析耗尽 |

重试次数：`timeplanner.plan.parse-retry` 默认 2（即最多 3 次尝试）。

### 1.3 异步与线程池

- `@Async("planExecutor")`，池配置：core=2 / max=4 / queue=20 / AbortPolicy
- 批量 30 条时第 25+ 个提交会被 `TaskRejectedException` 拒绝（需重试循环）
- `timeplanner.plan.async-timeout-seconds: 60` 是**死配置**——无 `@Value` 引用，前端 `GeneratingPanel.vue` 注释声称对齐后端超时但实际不存在

---

## 二、离线（RULE）vs 在线（LLM）输出对比

### 2.1 两条路径的本质差异

| 维度 | RULE（`RulePlanGenerator`） | LLM（`LlmPlanGenerator`） |
|---|---|---|
| 生成方式 | 确定性模板，按 scene/daysLeft/subjects/budget 机械分配 | 模板 + JSON Schema，模型自由生成 |
| `baseLevel` | ❌ 不读取 | ✅ 读取并用于科目倾斜 |
| 科目分配 | 均匀分配（如 24/24/24） | 按基础薄弱度倾斜（如 39/32/23） |
| 任务标题 | 占位式（"复习数学"） | 具体到知识点单元 |
| 成本 | 零 token | prompt ~844 + completion 6k~19k |
| 延迟 | 毫秒级 | 27~82 秒（正常），最长 899 秒（解析失败长尾） |

### 2.2 实测样本对比

| 指标 | id=10（LLM） | id=38（RULE） |
|---|---|---|
| 场景 | EXAM，3 科目 | EXAM，3 科目 |
| 基础 | BASIC | INTERMEDIATE |
| 周投入 / 天数 | 12h / 121 天 | 10h / 66 天 |
| 任务总数 | 94 | 72 |
| ΣestMinutes | 11,016 | = budget（贴线） |
| priority 分布 | 54/30/10（57%/32%/11%） | 44/21/7（61%/29%/10%） |
| 科目分布 | 数学39 / 英语32 / 政治23 | 24 / 24 / 24 |
| prompt / completion tokens | 846 / 19,293 | — |
| 延迟 | 81.5s | <1s |

> ⚠️ 两样本输入维度不同（基础/周投入/天数），不能全归因于 RULE vs LLM，仅作演示。S1~S4 对比实验须同 PlanContext 双跑。

### 2.3 降级路径的双峰耗时

| 失败类型 | 耗时 | 用户感知 |
|---|---|---|
| 401/402（鉴权/余额） | 434ms | 秒级降级，几乎无感 |
| 响应体解析失败 | **899s** | 前端 60s 轮询超时回列表后，再等 ~15 分钟才出规则结果 |

"降级=永远快"是错觉。墙钟超时（90s `orTimeout`）修的正是这条尾巴。

---

## 三、提示词工程

### 3.1 模板组织

模板以数据库种子存在 `prompt_template` 表，非硬编码：

| code | scene | 核心差异 |
|---|---|---|
| `EXAM_PLAN` | EXAM | 任务 30~180min，阶段递进如"基础→强化→真题→冲刺" |
| `SKILL_PLAN` | SKILL | 任务 20~90min，同技能项每周 ≥3 次重复 |

加载：`promptService.loadActive(scene)` → `render(templateText, ctx.toMap())` 替换 `{占位符}`。

### 3.2 模板正文结构（EXAM_PLAN）

**① 角色设定**
> 你是一名资深备考规划师……

**② 上下文注入块**（`{goalTitle}` `{goalType}` `{deadline}` `{daysLeft}` `{weeklyHours}` `{dailyMinutes}` `{baseLevel}` `{subjects}` `{referenceMaterial}`）

**③ 任务定义 + 硬预算**
> 全部任务的 estMinutes 之和不得超过 {budgetMinutes} 分钟。

**④ 领域约束（7 条）**
1. 阶段 3~5 个，目标递进
2. 原子任务 30~180min，标题具体到科目+内容单元（给正例+反例）
3. priority 1/2/3 ≈ 60%/30%/10%
4. 薄弱科目前置且占比更高
5. daysLeft<30 压缩
6. 不输出日期
7. 严格 JSON，不输出其他内容

### 3.3 完整 Prompt 构成

模板渲染后**拼接 JSON Schema**（`LlmPlanGenerator:60`）：

```java
String fullPrompt = rendered + "\n\n" + converter.getFormat();
```

`BeanOutputConverter<PlanSuggestion>` 从 record 自动生成 Schema，输出结构：

```json
{
  "planName": "string",
  "phases": [{ "name": "string", "goal": "string",
    "tasks": [{ "subject": "string", "title": "string", "estMinutes": 0, "priority": 0 }] }]
}
```

### 3.4 L1 自我修正机制

解析失败时不立即降级，把错误拼回 prompt：

```
上次输出解析失败，错误信息：{msg}
请严格按上述 JSON 格式重新输出，不要输出任何 JSON 以外的内容。
```

重试 ≤ `parseRetry`（默认 2）次。

### 3.5 约束遵守实测（id=10）

| 约束 | 要求 | 实测 | 结论 |
|---|---|---|---|
| priority 分布 | 60/30/10 | 57/32/11 | ✅ 遵守 |
| 预算 Σest≤budget | 硬约束 | 11016=11016 | ✅ 精确贴线 |
| baseLevel 感知 | 薄弱倾斜 | 39/32/23 | ✅ 遵守 |
| 阶段数 | 3~5 | 4 | ✅ 遵守 |
| 无 JSON 外内容 | 第 7 条 | ~50% token 是解释 | ❌ 未遵守 |

### 3.6 提示词工程缺口

1. **无任务总数上限** → 94 任务致 completion 19293 tokens（均值 1.7x）。模型倾向用满预算=生成大量短任务。需加"任务总数 ≤ 60"。✅ 已修复
2. **第 7 条执行不到位** → `BeanOutputConverter` 靠正则提取 JSON，~50% completion 浪费。需 prompt 强化 + `max-tokens: 8192`。✅ 已修复（max-tokens: 8192）
3. **priority 分布缺示例**：只有比例描述无数值示例，n=1 遵守但策略/温度变化时稳定性待验证。
4. **`baseLevel` 自由文本**：模型能理解，但 RULE 路径根本不读——这是 LLM 相对 RULE 的核心优势（见发现 B）。

### 3.7 模型名与 thinking 模式（根因级发现）

A/B 对照实测（同一 prompt，max_tokens=500）：

| 模型名 | content 字段 | reasoning_content | 模式 |
|---|---|---|---|
| `deepseek-v4-flash` | **空** | 2000+ 字符推理 | thinking |
| `deepseek-flash` | **空** | 2000+ 字符推理 | thinking |
| `deepseek-chat` | **非空（JSON）** | 0 | non-thinking ✅ |

**根因**：`deepseek-flash` / `deepseek-v4-flash` 默认开启 thinking 模式，推理过程输出在 `reasoning_content`，正式回答在 `content`。当 max_tokens 被推理耗尽时，`content` 为空串 → `BeanOutputConverter` 解析 `""` 失败 → 一次解析率从 ~50% 暴跌至 20%。

**修复**：切换到 `deepseek-chat`（官方 non-thinking 别名，底层仍是 flash 模型按 Flash 价计费），`content` 直接返回 JSON。代码无需改（Spring AI `getText()` 读的就是 content）。

---

## 四、审计发现

### 4.1 事实修正

**❌ 修正 1：priority 不是全 1**

| 样本 | priority 分布 | 比例 |
|---|---|---|
| id=38（RULE） | 1×44 / 2×21 / 3×7 | 61% / 29% / 10% |
| id=10（LLM） | 1×54 / 2×30 / 3×10 | 57% / 32% / 11% |

LLM 几乎完美遵守 60/30/10 提示词约束——"量化约束可被模型遵守"的直接论文素材。注意：是**实测遵守**而非校验保证，L2 只修非法值不修分布，换策略/模型时仍可能违约。

**❌ 修正 2："费用约 ¥0.03/次"口径不严谨（已核实官方单价）**

官方定价（模型名 `deepseek-flash`，旧名 `deepseek-v4-flash` 已下线但路由至此）：

| 计费项 | 空闲时段 | 高峰时段（工作日 9-12/14-18） |
|---|---|---|
| 输入（缓存未命中）/百万tokens | ¥1 | ¥2 |
| 输出 /百万tokens | ¥4 | ¥8 |

id=10 单次 846 prompt + 19,293 completion，是平均样本的 1.7 倍。按官方价测算：

| 样本 | 空闲时段 | 高峰时段 |
|---|---|---|
| 均值（completion ~11,354） | ¥0.046 | ¥0.093 |
| id=10（completion 19,293） | ¥0.078 | ¥0.156 |

"¥0.03/次"低于实际空闲均值（¥0.046），且未考虑高峰双倍与 completion 长尾。实际单次成本区间约 **¥0.046 ~ ¥0.156**。

**✅ 核对无误**：任务数（94 vs 72）、阶段结构、时长分布、id=2 错 key 434ms 降级、"响应 30~90 秒"（实测 27.7~81.5s）。

### 4.2 隐藏问题清单（按重要性排序）

**1. "任务数更多=覆盖更细"是把缺陷当卖点**
94 任务 = completion 19293 tokens + 81s 延迟 + 前端渲染 94 行可编辑表格 + 全量保存出错面。**任务粒度应由模块 E 排程拆，不由模块 D 意图层一次吐完**。"任务总数 ≤ 60"治理再次成立。

**2. ~50% completion 浪费在 JSON 外**
id=10 completion=19293，94 任务 JSON 本身约 8k tokens，剩余 ~50% 是解释文本/重复。`BeanOutputConverter` 只提取 JSON。prompt 第 7 条未执行到位。max_tokens + prompt 强化收益空间大：同样质量下成本可砍近半。

**3. 降级耗时双峰，对比只写了好的一半**
401/402 秒级降级（434ms）✓；响应体解析失败型要 899 秒。墙钟超时修的正是这条尾巴。

**4. 横幅语义混淆**
前端 `PlanPreviewStep.vue` 判断 `plan.generator === 'RULE'` 就显示 warning——**主动离线用户也看到黄色警告**。改进：后端传"配置意图"，区分"离线模式"（中性）与"在线但降级"（警告）。

**5. 对比样本不控制变量**
id=10（BASIC/12h/121天）vs id=38（INTERMEDIATE/10h/66天），输出差异不能全归因于 RULE vs LLM。S1~S4 须同 PlanContext 双跑，指标建议加：Σest/budget 贴线率、priority 合规率、单次 token 成本、标题信息量。

### 4.3 论文级发现

**发现 A：模型精确贴预算线生成**

id=10 的 Σest=11016 分钟，budget = 12h × 17 周 × 60 × 0.9 = **11016——分毫不差**，L2 缩放零触发。这是"预算硬约束被模型遵守"的最硬证据。同时暴露风险：模型有"贴线"倾向，若贴的是 ×1.1 容差线，总量会超预算 10%——**L2 缩放防线至今未被真正考验过**。

**发现 B：真正差距是"是否感知用户"**

LLM 拿到 BASIC，给数学 39 / 英语 32 / 政治 23（向薄弱科目倾斜，遵守提示词第 4 条）；RULE 拿到 INTERMEDIATE，仍给 24/24/24 机械均匀——**`baseLevel` 在 RULE 路径里根本没被读过**。这比"任务标题是占位符"本质得多，是论文"为什么需要 LLM"的核心论据。

---

## 五、待确认清单

| 项 | 依赖 | 状态 |
|---|---|---|
| ~~v4-flash 计费单价~~ | 已核实（见 4.1 修正 2）：空闲均值 ¥0.046、高峰 ¥0.093，长尾 id=10 高峰达 ¥0.156 | ✅ |
| ~~批量测试轮询上限 600s~~ | 已修复：600s→900s | ✅ |
| ~~L1 临时性错误退避重试~~ | 已修复：429/超时/5xx 退避重试(call-retry=2) | ✅ |
| ~~thinking 模式污染 content~~ | 已修复：模型名 deepseek-flash → deepseek-chat（non-thinking 别名） | ✅ |
| ~~批量验收达标~~ | 2026-10-31 重跑：一次解析 100%(30/30)、L3 降级 0、FAILED 0、耗时 93s | ✅ |
| priority 合规率稳定性 | S1~S4 实验前，跨策略/温度验证（当前 n=1） | ⏳ |
| ~~横幅语义拆分~~ | 已修复：PlanVO 加 llmEnabled 字段，区分主动离线(中性)与在线降级(警告) | ✅ |
| L2 缩放防线测试 | 构造 Σest > budget 的样本，验证缩放是否正确触发 | ⏳ |
| 失败调用 usage 留痕 | 异常体不含 usage，失败路径 prompt/completion tokens 记 null；402 已计费 token 不进统计 | ⚠️ 已知限制 |
| ~~deepseek-flash 模型名 hello-world 验证~~ | 已验证：200 OK，model=deepseek-flash，usage 正常返回 | ✅ |

---

## 六、修复计划（已执行）

**P0（成本与稳定性）** ✅
- ① prompt 加"任务总数 ≤ 60"（schema + 存量模板 UPDATE）
- ② `LlmPlanGenerator` 90s 墙钟超时（`CompletableFuture.orTimeout`），复活死配置 `async-timeout-seconds`
- ③ `application.yml` 加 `max-tokens: 8192`，`async-timeout-seconds` 60→90，模型名 `deepseek-v4-flash`→`deepseek-flash`

**P1（死锁与超时生效）** ✅
- ④ `replaceTree` 改"先查主键再 DELETE BY id"破 gap lock
- ⑤ `LlmClientConfig` 加 `@Primary` 让自定义 RestClient 超时真生效，readTimeout 60s→95s
- ⑥ 前端轮询 60s→120s

**P2（UX）** ✅
- ⑦ 列表过滤 FAILED 状态，僵尸记录不再堆积
- ⑧ `PlanVO` 加 `llmEnabled` 字段，横幅区分主动离线(中性)与在线降级(警告)

**P3（重试与测试健壮性）** ✅
- ⑨ 批量测试轮询上限 600s→900s（墙钟 90s×max4 并发×30 用例最坏≈675s，避免提前截断出假数据）
- ⑩ L1 临时性错误退避重试：429/超时/5xx/网络异常指数退避(2s/4s)重试 `call-retry=2` 次；401/402/404 非临时性错误直接降级。提取 `callWithRetry`/`isTransient`/`unwrap` 辅助方法，cause 链遍历 `RestClientResponseException` 取状态码

**已知限制**
- 失败调用 usage 留痕：异常体不含 token 用量，402 等失败路径 `promptTokens`/`completionTokens` 记 null，已计费 token 不进成本统计。论文成本指标需注明此缺口。
- `orTimeout` 不中断底层 HTTP 线程：超时后调用线程继续挂在公共 ForkJoinPool 直到 95s readTimeout 兜底。用户路径 90s 必返回不受影响，仅批量场景后台有短暂残留线程。

**重跑前必做**
- ~~`deepseek-flash` 模型名 hello-world 验证~~：已通过，进而发现 thinking 模式根因（见 3.7）。已切换 `deepseek-chat`（non-thinking）。

**验证**：后端 18 单元测试通过，前端 build 通过。
