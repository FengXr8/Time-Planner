# 模块 D 对话壳（B1）实现方案

> 版本 v1.4 · 2026-11-04 · 状态：**待确认，未动任何代码**
> v1.3 → v1.4 修订（第四轮评审阻塞项）：①死任务接管改 `generation_attempt` 执行令牌——`updated_at` 不可靠（合法生成链最长约 14 分钟，10 分钟阈值会误杀活任务；且 `WHERE status=GENERATING` 选不出唯一重启者），改为 attempt CAS 唯一授权，阈值提至 20 分钟，残余风险显式声明；②统一 SUMMARY_CONFIRM 字段映射（不存在 `status=SUMMARY`：收集期 status=OPEN ∧ stage=SUMMARY_CONFIRM，提交后双置 GENERATING）；③FAILED 重试可行性已对照现有代码核实（replaceTree `@Transactional` 全量替换、generateAsync 入口守卫要求 GENERATING），前置条件与验收用例落文。
> v1.2 → v1.3 修订（第三轮评审阻塞项）：①生成时序重排——**先关联落库再启动异步**（insert → 锁内写回 plan_id → generateAsync），并确立"生成状态完全以 study_plan 为准，会话只保存关联 ID"口径；②FAILED 重试语义闭合——复用同一失败计划，`FAILED→GENERATING` 状态条件更新充当唯一执行令牌；死任务判定（GENERATING 超 10 分钟可安全重启）；③`chat_session_id` 迁移完整步骤（预检/NULL 兼容/失败提示/插入映射验证）；④messages 幂等命中返回该轮原始回复；⑤confirm 契约补全（expectVersion + 写槽位幂等语义）；⑥状态组合表（status × stage × plan.status 合法矩阵）；⑦工期 5 天按功能拆阶段验收。
> v1.1 → v1.2：messages 短事务原子提交 / study_plan.chat_session_id 唯一键幂等 / msg_count 口径 / 会话内复合唯一 / clarification 内部字段 / 删"年初" / schema 幂等段。
> v1.0 → v1.1：必填槽位统一校验 / 日期解析规则 / 会话并发 CAS / 30 轮语义 / DEGRADED 拆分 / 输出契约定型 / slots 版本化 / 脱敏口径。
> 上游文档：《模块D-对话式智能体创建-需求与设计口径.md》（2026-10-30）、《模块D-Agent化设计方案.md》§2 B1

---

## 0. 已确认决策（2026-11-04）

| # | 决策点 | 结论 |
|---|---|---|
| 1 | 参与点③（计划生成） | **先接现有链路**：对话层组装 `study_plan`（含 chat_session_id，GENERATING）→ 触发 `PlanGenerateService.generateAsync`（单次生成 + L2 校验 + L3 兜底，行为与表单版一致）。PlanAgentLoop 后补，对话层接口不变 |
| 2 | Agent 话术口径 | **严格模板**：LLM 只做理解，用户可见回复全部出自 `StageTexts` 固定模板；参与点 DTO 的 `clarification` 仅供状态机内部决策/日志 |
| 3 | MATERIAL 阶段 | **纯文本粘贴**（本期需求变更，B1 收缩）：进 `referenceMaterial`（≤5000 字）；`plan_material` 建表不写入，PDF 归 B2（W13 后）。论文与验收按文本粘贴口径 |
| 4 | 验收环境 | DeepSeek 余额已解决，开发完直接 LLM 模式实测 |

**衍生口径**：
- LLM 不产出日期、不产出数值换算；DEADLINE 阶段 LLM 完全退出。
- **生成状态权威源 = `study_plan.status`**（v1.3 确立）：会话的 `status=GENERATING` 仅表示"已提交生成请求"；会话任何恢复/展示路径联查计划实时状态，绝不把计划终态误判为进行中。

---

## 1. 槽位模型与统一必填校验

### 1.1 槽位清单

| 槽位 key | 类型/约束 | 必填（生成） | 收集阶段 | 收集方式 |
|---|---|---|---|---|
| `goalType` | EXAM/SKILL | ✔ | GOAL_TYPE | chips 点击（确定）或文本规则匹配（LLM 不参与） |
| `title` | ≤100 字 | ✔ | GOAL_DETAIL→SUMMARY | LLM② 生成初稿，SUMMARY 可改 |
| `goalDetail` | ≤200 字 | ✘（中间槽位） | GOAL_DETAIL | LLM② 抽取；仅用于科目推断与 title 初稿 |
| `subjects` | 1~N 个，单项≤50 字 | ✔ | SUBJECT_INFER/CONFIRM | LLM① 推断 + 多选框增删改（确定） |
| `deadline` | 未来日期 | ✔ | DEADLINE | 确定性解析器（§2.1） |
| `weeklyHours` | 0.5~70 | ✔ | HABIT | LLM② 抽数字+单位，代码换算 |
| `baseLevel` | ZERO/BASIC/INTERMEDIATE/ADVANCED | ✔ | ASSESS | 模板四选项（确定） |
| `referenceMaterial` | ≤5000 字 | ✘ | MATERIAL | 粘贴文本直存，可跳过 |
| `categoryId` | — | ✘ | 不收集 | 对话通道不关联分类 |

### 1.2 槽位完整性唯一标准

`ChatSlotCodec.validateRequiredSlots(slots)`，SUMMARY 渲染与 generate 共用：

```
必填 = goalType ∧ title ∧ subjects(≥1) ∧ deadline ∧ weeklyHours ∧ baseLevel
```

- `goalDetail` 不参与必填（中间槽位）；科目推断在缺失时退化以 title + goalType 为输入。
- generate 校验失败 → 400 + 缺失字段清单；SUMMARY 按同一清单展示"还差什么"。
- 类型映射：升学考试/考公考研 → EXAM；资格证书/其他 → SKILL。

---

## 2. 状态机与状态组合表

```
收集流：IDLE → GOAL_TYPE → GOAL_DETAIL → SUBJECT_INFER → SUBJECT_CONFIRM →
        DEADLINE → HABIT → ASSESS → MATERIAL(可跳过) → SUMMARY_CONFIRM
生成流：GENERATING(stage) ；任一阶段可 CLOSED(用户放弃)
```

### 2.1 阶段一览

| 阶段 | 推进方式 | LLM 参与点 | 失败降级 |
|---|---|---|---|
| IDLE→GOAL_TYPE | 创建会话即发第一问（模板，4 选项） | — | — |
| GOAL_TYPE | chips 点击；文本关键词规则，不中→模板重问（不走 LLM） | — | 模板重问 |
| GOAL_DETAIL | 模板追问（EXAM：院校+专业；SKILL：想学什么到什么程度） | **②** GoalDetailExtraction | 逐项模板追问 |
| SUBJECT_INFER | LLM① 推断 → 多选框确认 | **①** SubjectsInference | 失败 → 模板请用户手填科目直接进 SUBJECT_CONFIRM |
| SUBJECT_CONFIRM | checkbox 增删改（确定，零 LLM） | — | — |
| DEADLINE | 确定性解析器（§2.2）；成功 → 确认卡片 | —（LLM 退出） | 模板给格式示例重问 |
| HABIT | LLM② HoursExtraction；换算与范围判定由代码 | **②** HoursExtraction | 抽不出 → 模板直接问数字 |
| ASSESS | 模板四选项 | — | — |
| MATERIAL | textarea 粘贴（≤5000 字，confirm 通道）或"跳过" | — | — |
| SUMMARY_CONFIRM | 槽位总览 + 缺失清单；"要改"回跳对应阶段 | — | — |
| GENERATING | POST generate（§4.3）→ planId → 前端跳 GeneratingPanel | **③**（现有链路） | 计划 FAILED → generate 重试（§4.3-④） |

### 2.2 日期确定性解析规则（DEADLINE 唯一真相源）

- 基准：`LocalDate.now(ZoneId.of("Asia/Shanghai"))`。
- 支持格式（按序尝试，首个命中）：① `yyyy-MM-dd`、`yyyy/M/d`、`yyyy年M月d日`（含"2027.12.20"）；② `yyyy年M月`/`X月底`（取当月最后一日，无年份取最近未来）；③ "年底/年末"→当年 12-31、"明年年底"→明年 12-31。（v1.2 起**删除"年初"映射**，按不支持处理。）
- 纯相对表述（"下个月""半年后""尽快""年初"）不支持 → 模板要求具体日期。歧义命中多条 → 取最保守（最晚）且必须经确认卡片。
- 确认卡片：`confirm:{kind:'DEADLINE', value, display}`，用户点击才入槽。
- 有效性：解析成功即判 `> 今天`，否则重填（含 12 月下旬说"年底"的临界 → 歧义重问）。generate 前复验，失败回跳 DEADLINE。
- 语义以 §9 StageHandlerTest 用例表定稿。

### 2.3 状态组合表（v1.3 新增，服务端守卫非法组合）

| session.status | stage | plan.status（联查） | 含义 | 允许操作 |
|---|---|---|---|---|
| OPEN | 收集阶段之一 | null（或历史遗留） | 收集中 | messages / confirm / generate / DELETE |
| GENERATING | GENERATING | GENERATING | 已提交，生成中 | GET（前端轮询计划详情）；DELETE **允许**（关会话不影响已提交的异步生成，计划照常跑完，仅入口关闭） |
| GENERATING | GENERATING | DRAFT / CONFIRMED / COMPLETED | 生成成功，只读保留 | GET（返回 planId 跳预览）；DELETE |
| GENERATING | GENERATING | FAILED | 生成失败 | **generate 重试**（§4.3-④）；GET；DELETE |
| CLOSED | 任意 | 任意 | 用户放弃 | 仅 GET |

- 非法组合（如 OPEN ∧ stage=GENERATING、GENERATING ∧ stage=收集阶段）在写入侧由流转表约束，读取侧守卫直接 409/重置为合法最近态。
- 计划成功后会话**维持 GENERATING 只读保留**，不自动转 CLOSED（保留断线恢复入口）；关闭只有用户 DELETE 一个来源。

**其余守卫**：30 轮上限 = 停用 LLM 理解（不强制推进，见 v1.2 口径：msg_count 计用户文本轮数、confirm 不计、成功提交才递增）；同 user OPEN 会话上限 3；跨用户 404。

---

## 3. LLM 参与点设计（ChatLlmService，独立于生成器）

### 3.1 实现要点

- 不复用 `LlmPlanGenerator`（条件 Bean）：`ChatLlmService` 直接注入 `ChatClient.Builder` 自行 `build()`，与 `timeplanner.plan.generator` 解耦。
- `timeplanner.plan.chat.llm-enabled`（默认 true）：false 时参与点①②直接走降级路径。
- 超时：`orTimeout()` 墙钟语义，单次 8s，退避重试 1 次。
- 留痕：`llm_call_log`，`scene=CHAT_INFER / CHAT_EXTRACT`；已核实 `plan_id BIGINT NULL`、`raw_response` 仅存模型输出截断 2000——零表结构改动。

### 3.2 输出契约（按阶段定型）

```java
public record SubjectsInference(List<String> subjects, String basis) {}
public record GoalDetailExtraction(String goalDetail, String titleSuggestion,
                                   boolean needClarify, String clarification) {}
public record HoursExtraction(BigDecimal amount, String unit /* DAY|WEEK */,
                              boolean needClarify, String clarification) {}
```

- 每阶段专属 DTO + `ChatSlotCodec` 字段级校验才入槽。
- `clarification` 为内部字段，不进用户可见回复。
- 提示词入库：CHAT_SUBJECT_INFER v1 / CHAT_GOAL_DETAIL v1 / CHAT_HOURS_EXTRACT v1（永不硬编码）。

### 3.3 降级矩阵

| 故障 | 处理 |
|---|---|
| 参与点①②超时/解析失败（重试后仍败） | 模板降级话术（手填科目/表单式追问），会话不中断，`degrade_streak+1` |
| 连续 2 轮降级 | `session.degraded=1`（质量标记，stage 不变）+ 前端"转表单创建"按钮 |
| 30 轮上限 | 停用 LLM 理解，确定性控件照常 |
| 答非所问 | needClarify=true → 模板追问（仅成功抽取清零 streak） |

### 3.4 脱敏口径

记录 user_id/scene/template_id/tokens/latency/parse_success/error_msg/raw_response（模型输出截 2000）；不落 prompt 全文、用户原文、槽位摘要；error_msg 携带输入片段时截 100 字符。

---

## 4. 数据与并发契约

### 4.1 表结构（db/schema_plan_chat.sql）

```sql
CREATE TABLE IF NOT EXISTS `plan_chat_session` (
    `id`             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '会话ID',
    `user_id`        BIGINT      NOT NULL COMMENT '所属用户',
    `stage`          VARCHAR(30) NOT NULL DEFAULT 'IDLE' COMMENT '流程位置',
    `slots`          JSON        NULL COMMENT '已收集槽位（含 _v 版本号）',
    `plan_id`        BIGINT      NULL COMMENT '关联计划ID（冗余展示；权威关联在 study_plan.chat_session_id）',
    `status`         VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/GENERATING/CLOSED',
    `degraded`       TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '质量标记（非阶段）',
    `degrade_streak` INT         NOT NULL DEFAULT 0 COMMENT '连续降级轮数（成功抽取清零）',
    `msg_count`      INT         NOT NULL DEFAULT 0 COMMENT '用户文本轮数（messages 成功提交才+1；confirm 不计；上限30）',
    `version`        INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    `created_at`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`), KEY `idx_user_status` (`user_id`, `status`)
) ENGINE = InnoDB COMMENT = '计划创建对话会话表';

CREATE TABLE IF NOT EXISTS `plan_chat_message` (
    `id`            BIGINT  NOT NULL AUTO_INCREMENT COMMENT '消息ID',
    `session_id`    BIGINT  NOT NULL COMMENT '所属会话',
    `role`          VARCHAR(10) NOT NULL COMMENT 'USER/AGENT',
    `content`       TEXT    NOT NULL COMMENT '正文（服务端限长：普通≤2000，MATERIAL≤5000）',
    `client_msg_id` VARCHAR(64) NULL COMMENT '会话内幂等键（USER 必填、服务端校验；AGENT 恒 NULL）',
    `stage`         VARCHAR(30) NULL COMMENT '发出时所处阶段',
    `meta`          JSON    NULL COMMENT '结构化元数据',
    `created_at`    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_session_client_msg` (`session_id`, `client_msg_id`),
    KEY `idx_session` (`session_id`)
) ENGINE = InnoDB COMMENT = '计划创建对话消息表';

CREATE TABLE IF NOT EXISTS `plan_material` ( ...同 v1.0 原稿，B2 预留不写入... );
```

- slots JSON 内固定 `"_v": 1`，按版本做白名单 + 类型/长度/枚举校验。
- **schema 升级方式（§4.4 完整步骤）**：CREATE 只保首建，结构升级走脚本尾部幂等 ALTER 段。

### 4.2 messages：短事务原子提交

```
① 读会话（version=v, status, stage, slots, msg_count）+ 守卫（§2.3 组合表；30 轮 → LLM 关闭模式）
② 幂等预检：SELECT 按 (session_id, client_msg_id) 查 USER 消息
   → 命中：返回该轮原始结果（该 user 消息 + 其后紧邻的 agent 回复）+ 当前快照；
     前端以完整历史重绘（明确口径：快照含可能的新消息，渲染按消息序列即最终一致）
③ 处理（参与点①②、确定性解析）——事务外；并发下可能重复调用 LLM（成本明确接受）
④ 单个短事务（原子）：
   a. CAS：UPDATE session SET stage/slots/msg_count+1/degrade_streak/version=version+1
      WHERE id=? AND version=v
   b. INSERT user 消息  c. INSERT agent 回复（client_msg_id=NULL）
   → a 为 0 行 → 整体回滚，返回 409 + 快照
   → b 唯一键冲突（③处理期间另一请求已提交同 ID）→ 整体回滚，转②幂等命中路径返回原结果
   → 任何写失败 → 整体回滚（会话不前进、历史无残缺）
⑤ 提交后返回 {reply, stage, slots, confirm?, options?}
```

- 崩溃窗口：②③期间崩溃未触碰数据，重试天然安全；④单事务由 InnoDB 保证。无恢复逻辑。
- USER 消息 client_msg_id 前端生成（UUID），服务端必填校验。

### 4.3 generate：数据库级幂等 + 异步竞态闭环（v1.4 修订）

**时序原则（v1.3 确立）：先关联落库，再启动异步**——计划插入后立刻在锁内写回 `session.plan_id`，之后才触发 `generateAsync`。消除"后台任务已完成而会话尚不知情"的窗口。

计划创建在 `PlanChatService.createPlanForSession()`（纯新增）：组装 `StudyPlan` 实体（含 chat_session_id、status=GENERATING、generation_attempt=1）→ `studyPlanMapper.insert` → 后续触发 `generateService.generateAsync(planId)`（TaskRejectedException → markFailed，与表单通道同款收尾）。不修改 `StudyPlanService`。

```
① SELECT ... FOR UPDATE 锁会话行
② 分支（plan 状态一律以 study_plan 实时读为准）：
   a. plan_id≠null ∧ plan.status=GENERATING：
      若 generation_lease_until ≥ now() → 视为生成中，返回 planId（前端继续 2s 轮询）
      若 lease_until < now()（含 NULL）→ 判定死任务 → 走 ④-b 接管
   b. plan_id≠null ∧ plan.status ∈ DRAFT/CONFIRMED/COMPLETED → 幂等返回 planId（终态，不重跑）
   c. plan_id≠null ∧ plan.status=FAILED → 走 ④-a 受保护重试
   d. plan_id=null → 按 chat_session_id 反查 study_plan：
      查到 → 锁内写回 plan_id → 按其状态转 a/b/c；查不到 → 走 ③
   e. status=OPEN ∧ stage=SUMMARY_CONFIRM ∧ 必填校验通过 → 走 ③
      （v1.4 修正：不存在 status=SUMMARY——收集期恒为 status=OPEN ∧ stage=SUMMARY_CONFIRM；
       提交后 status 与 stage 双置 GENERATING，与 §2.3 组合表统一）
   f. 校验失败 → 400 + 缺失字段清单
③ 新建（锁外）：insert study_plan（含 chat_session_id, status=GENERATING, generation_attempt=1,
   generation_lease_until=now()+20min）
   → DuplicateKeyException（uk_chat_session，并发第二请求）→ 反查既有 planId → 锁内写回 → 转②
④ 受保护触发（两类执行令牌，均在锁内完成；影响行数 0 → 返回快照，不触发）：
   a. FAILED 重试：UPDATE study_plan SET status=GENERATING, generation_lease_until=now()+20min
      WHERE id=? AND status=FAILED
      → 1 行 = 唯一胜利者 → ⑤
      前置条件（v1.4 已对照现有代码核实）：
      - generateAsync 入口守卫 `!STATUS_GENERATING → return`：翻转是触发生效的必要条件 ✓
      - FAILED 计划无残留树：replaceTree 为 @Transactional(rollbackFor=Exception) 全量替换
        （PlanTreeService.java:47 实测），落树失败即整体回滚——FAILED 只出现在"无树"或
        "树完整但状态 FAILED"，重试经 replaceTree 全量替换同版本树，无重复子记录 ✓
      - FAILED 是异步终态（markFailed 后无存活任务），翻转无并发叠加执行 ✓
   b. 死任务接管：UPDATE study_plan SET generation_attempt = generation_attempt + 1,
      generation_lease_until = now() + 20min
      WHERE id=? AND generation_attempt = <本次读到的值>
      → 1 行 = 唯一取得本次重启授权者 → ⑤
      → 0 行 = 他请求已抢先授权 → 返回快照（不重复触发）
⑤ 释放锁 → generateAsync(planId)（TaskRejectedException → markFailed）
   注：异步完成时机无关紧要——会话展示永远联查 plan.status（§2.3），DRAFT/FAILED 均被正确识别
```

**死任务判定与唯一执行权（v1.4 重做）**：
- 放弃 `updated_at` 判据：它可能被其他路径刷新，且合法生成链最长可达约 14 分钟（callWithRetry 3 次调用 × 90s orTimeout + 退避，再乘 parseRetry 3 次解析尝试）——10 分钟阈值会误杀活任务。
- **租约 + 令牌双字段**（评审建议的 generation_attempt/lease_until 组合）：
  - `generation_lease_until`：**只在对话触发路径写入**（新建/重试翻转/接管三种授权动作统一设 now()+20min），生成流程内部从不更新该列 → 不存在"被生成中其他更新误刷新"的问题；判死 = `status=GENERATING ∧ lease_until < now()`（NULL 视为已过期）。
  - `generation_attempt`：单调递增 CAS（`WHERE generation_attempt=<读到的值>`）保证**接管触发权唯一**——任何时刻至多一个请求取得本次重启授权并触发 generateAsync；不存在 `WHERE status=GENERATING`（前后状态相同）选不出唯一者的空窗。
- 阈值 20 分钟 > 合法存活上限约 14 分钟，正常任务不误判（租约在正常完成/失败后不再续期也无妨——非 GENERATING 状态不走 ②a 分支）。
- **残余风险（显式声明并接受）**：任务若在 > 20 分钟后仍存活（仅剩系统级停顿超出内部超时保护的情形），接管产生双任务并发写同一 (plan_id, version)——replaceTree 为全量替换语义、last-write-wins，最坏为整树被后完成者覆盖，无脏数据混合；接管事件记应用日志。单实例毕设场景可接受，多实例归论文展望。

其余不变：
- **崩溃恢复**：insert 自带 chat_session_id → ②d 反查必达；孤儿计划仅手改数据库才可能出现（验收 SQL 预期 0 行）。
- **会话 CLOSED 触发**：仅用户 DELETE（生成中 DELETE 允许，异步照常完成）；DRAFT 后只读保留。
- 断线恢复：GET session → 联查 plan.status → 前端按组合表路由（生成中继续轮询 / 成功跳预览 / 失败给出重试按钮）。

### 4.4 `study_plan` 迁移完整步骤（v1.4，写入 schema_plan_chat.sql 尾部幂等段）

```sql
-- 按项目既有先例（schema_module_e.sql）：information_schema 预检 + PREPARE/EXECUTE 动态执行
-- ① 加列（不存在才加；已存在跳过）：
--    chat_session_id BIGINT NULL COMMENT '对话会话ID（对话通道创建的计划）'
--    generation_attempt INT NOT NULL DEFAULT 0 COMMENT '生成授权令牌（§4.3-④b 接管 CAS；新建=1）'
--    generation_lease_until DATETIME NULL COMMENT '生成租约到期（授权时设 now()+20min；仅对话触发路径写入）'
-- ② 唯一键（不存在才建）：
--    查 information_schema.STATISTICS(index_name='uk_chat_session')
--    → 无则 ALTER TABLE study_plan ADD UNIQUE KEY uk_chat_session (chat_session_id)
-- ③ 数据兼容性：
--    - 旧数据 chat_session_id 全 NULL：MySQL 唯一索引允许多个 NULL，表单通道历史计划零影响
--      （写入预检 SELECT 确认无非空重复值）；generation_attempt 默认 0，表单通道计划不受影响
--    - 若预检发现重复非空 chat_session_id（正常不会出现）→ SELECT 出冲突行并报错中止，人工处理
-- ④ 失败处理（v1.4 收紧）：动态 ALTER 失败必须 **中止整个脚本**（报错退出），
--    明确输出失败步骤与冲突行查询语句——不允许"输出错误后继续部署"；
--    实现时在目标 MySQL 8.0.12 + mysql CLI < 逐条执行方式下验证中止行为（验收步骤 5 附检查项）
-- ⑤ 生效验证：插入映射由 MyBatis-Plus 实体自动完成（StudyPlan 加 @TableField 普通字段，
--    insert 自动纳入列清单）——验收 SQL 强制校验"对话通道插入的计划 chat_session_id 非空
--    且 generation_attempt=1、generation_lease_until 非空"
```

---

## 5. API（复用 plan:create / plan:view，不新增权限码）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/plan-chat/sessions` | 创建会话（OPEN≤3），返回 sessionId + 第一问 + 选项 meta |
| GET | `/api/plan-chat/sessions/{id}` | 恢复：消息历史 + stage + slots + planId + **planStatus（联查实时）** + degraded |
| POST | `/api/plan-chat/sessions/{id}/messages` | {content, clientMsgId}；§4.2；409+快照；axios timeout ≥30s |
| POST | `/api/plan-chat/sessions/{id}/confirm` | **{opKind, payload, expectVersion}**：CAS 守卫（version=expectVersion，0 行→409+快照）；写槽位为幂等赋值语义，双击/多标签页重复确认第二次 CAS 失败后前端重绘即见已生效结果，无需独立操作幂等键；SUMMARY"确认生成"按钮实际调 generate（有唯一键幂等）。**前端对 409 须先重绘再判断**：若槽位/阶段已是目标值 → 视为"冲突但已生效"，静默继续；仅当值确实不符才提示失败，避免用户误以为确认丢失 |
| POST | `/api/plan-chat/sessions/{id}/generate` | §4.3，返回 planId + planStatus |
| DELETE | `/api/plan-chat/sessions/{id}` | 关闭会话（CLOSED，数据不删；生成中允许，异步照常完成） |

消息只追加不改写。

---

## 6. 前端（纯新增 2 文件 + 3 接入点）

- `views/plan/PlanChatView.vue`：消息气泡流 + 输入框（clientMsgId）+ el-steps 进度 + 结构化控件（chips / 科目 checkbox / 日期确认卡片 / 大纲 textarea / 槽位总览与缺失提示）+ degraded 转表单按钮；409 自动重新 GET；恢复时按 planStatus 路由（生成中→轮询 / DRAFT→预览 / FAILED→重试按钮）。
- `api/planChat.js`：6 端点封装（messages timeout: 30000；confirm 携带 expectVersion）。
- 接入点：router `/plan-chat`（meta.permission='plan:create'）、MainLayout 菜单、StudyPlanView 入口按钮。

---

## 7. 配置增量（application.yml）

```yaml
timeplanner:
  plan:
    chat:
      llm-enabled: true
      slot-timeout-seconds: 8
      slot-retry: 1
      max-msg-count: 30
      max-open-sessions: 3
      stale-generating-minutes: 20   # 死任务判定门槛（§4.3-②a；> 合法生成链上限约 14 分钟）
```

---

## 8. 文件级改动清单

| 类型 | 文件 | 内容 |
|---|---|---|
| 纯新增 | `plan/chat/ChatSessionController.java` | 6 端点 |
| 纯新增 | `plan/chat/PlanChatService.java` | §4.2/§4.3 编排、守卫、CAS 短事务、createPlanForSession() |
| 纯新增 | `plan/chat/PlanChatStateMachine.java` | 阶段枚举 + 流转表 + 状态组合守卫（§2.3） |
| 纯新增 | `plan/chat/stage/StageHandler.java` + 9 处理器 + `StageTexts` | 每阶段处理逻辑与固定话术 |
| 纯新增 | `plan/chat/ChatLlmService.java` | 参与点①②，墙钟超时 + 退避重试 + 留痕 |
| 纯新增 | `plan/chat/ChatSlotCodec.java` | slots 版本化校验、validateRequiredSlots()、日期解析器、weeklyHours 换算 |
| 纯新增 | `plan/chat/entity/`×2 + `mapper/`×2 | MyBatis-Plus 实体 |
| 纯新增 | `plan/chat/dto/`×6 | VO/Request ×5 + 参与点 DTO×3 |
| 纯新增 | `db/schema_plan_chat.sql` | 3 表 + 3 条 prompt_template 种子 + §4.4 幂等迁移段 |
| 纯新增 | `test/.../chat/` 单测 4 个 | 见 §9 |
| 纯新增 | 前端 `PlanChatView.vue` + `api/planChat.js` | §6 |
| 接入点修改 | `study_plan` 表（schema 脚本内）+ `plan/entity/StudyPlan.java` | chat_session_id + uk_chat_session + generation_attempt + generation_lease_until；实体加三字段（@TableField，insert 自动映射） |
| 接入点修改 | `router/index.js`、`MainLayout.vue`、`StudyPlanView.vue`、`application.yml` | 各 1~3 行 |
| 不改 | 其余后端既有 Java 文件（StudyPlanService/PlanGenerateService 只调用不修改）、红线文件、GoalFormStep | 零改动 |

---

## 9. 单测与验收

**单测（不需要网络）**：
- `PlanChatStateMachineTest`：正向流转全路径；**非法状态组合拒绝**（§2.3 矩阵抽样）；30 轮后 LLM 停用、confirm 不计轮数；CLOSED 拒绝；跨用户 404。
- `StageHandlerTest`（日期语义规格）：goalType 映射；日期全规则（含"年底"12 月下旬临界歧义）；weeklyHours 超范围不静默修正；slots `_v` 校验。
- `ChatLlmServiceTest`：needClarify、解析失败降级、超时降级、streak 计数/清零、clarification 不外显。
- `ChatSessionConcurrencyTest`：CAS 冲突 409 零残留；client_msg_id 幂等返回**该轮原始回复**；消息写失败整体回滚；**generate 分支矩阵**（a 租约内生成中 / b 终态幂等 / c FAILED 重试 / d 反查恢复 / e OPEN∧SUMMARY_CONFIRM 新建 / f 缺槽 400）；**FAILED→GENERATING 条件更新并发仅一成功**；**generation_attempt CAS 并发接管仅一触发**；**租约过期才允许接管、租约内拒绝**；DuplicateKey 反查复用同一 planId；**FAILED 重试前置条件回归**（fake generator 两次生成不同树，验证 replaceTree 全量替换无残留）。

**验收步骤（按阶段拆分，对应工期排期）**：
1. D1 后端状态机离线可演示（rule + llm-enabled=false 全流程 → RULE 计划 DRAFT）；
2. D2 参与点 LLM 实测（科目推断/槽位抽取/留痕 SQL）；
3. D3 并发专项：双标签页 409、双击幂等、**并发 generate 单计划**、FAILED 重试仅一成功、租约过期接管仅一触发、生成后杀进程重启恢复（含 DRAFT 后 GET 路由正确）；
4. D4 前端双通道并存 + degraded 跳表单 + 断线恢复路由 + confirm"冲突已生效"静默处理；
5. D5 联调 + LLM 真实对话全链 + 孤儿计划检测 SQL（预期 0 行）+ `chat_session_id`/`generation_attempt`/`generation_lease_until` 校验 SQL + **迁移脚本失败中止行为验证**（人为制造冲突行，确认脚本报错退出而非继续部署）。

**DoD**：既有 16 单测不回归 + 新增全过；rule/llm 双模式全链路；提交按"纯新增 / 接入点修改"分开。

---

## 10. 工期与论文口径

- **工期 5 人天，按功能拆阶段验收**（D1 状态机 → D2 参与点 → D3 并发幂等 → D4 前端 → D5 联调实测），每阶段有独立可演示产物；超支时压缩 D5 的 LLM 实测轮次（功能以离线验收保底）。
- 论文口径："确定性状态机编排的多轮意图收集，LLM 仅在受控参与点出现，永不接管控制流"。实验素材：CHAT_INFER/CHAT_EXTRACT 成功率与轮均耗时。
- 需求变更标注：教材环节收缩为文本粘贴（PDF 归 B2），导师报备口径一致。
- 后续衔接：PlanAgentLoop 落地后，`createPlanForSession` 尾部替换为 loop.run(plan)，对话层零改动。
