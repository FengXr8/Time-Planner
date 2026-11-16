# 模块 D - 目标分类与考试信息框架 设计方案 v2.5

> 状态：**v2.5——目标分类框架决策已确认；ASSESS 按科目基础范围按用户最新意见修订**。v1 与代码现状严重不一致，后续版本据反馈重写。v2.1 修正数据语义/契约缺陷（§0.5）；v2.2 补清生成数据契约与核验证据强度（§0.6）；v2.3 明确缺省基础策略（§0.7）；v2.4 曾收缩 ASSESS 范围；**v2.5 恢复 R1 按目标类型条件式收集按科目基础，bySubject 等信息本期入会话但不进入生成上下文。**
> 范围：扩展现有 GOAL_TYPE 与 ASSESS 两阶段，新增 EXAM_PROFILE 阶段，覆盖考研/考公/教资/其他四类入口；R1 仅做分类与分流骨架，不联网、不缓存。
> 修订日期：2026-11-13（v2.5）。

---

## 0. v1 → v2 的核心修订

| # | v1 问题 | v2 修订 |
|---|---------|---------|
| 1 | 把"目标大类选择"误设计为新增阶段 `GOAL_ROUTE` | 代码已有 `ChatStage.GOAL_TYPE` 阶段（`GoalTypeHandler`），v2 改为**扩展该阶段**：把规则从 EXAM/SKILL 两类细化为 POSTGRAD/CIVIL/CERT/OTHER 四类。
| 2 | 用户点选四类卡片后还让 LLM 重新分类，存在用户选 A、模型分到 B 的风险 | v2 规则：用户点卡片 → 直接写 `goalType`/`goalTypeLabel`，**不调 LLM**。仅当用户输入自由文本且关键词规则未命中时，才让 LLM 做分类建议，前端展示候选让用户二次确认。 |
| 3 | 提议新增 `USER_PROFILE` 阶段收集用户基础 | 代码已有 `ChatStage.ASSESS` 阶段在收 `baseLevel` slot（ZERO/BASIC/INTERMEDIATE/ADVANCED 四选项）。v2 改为**扩展 ASSESS**：按目标类型条件式提问，仍单阶段、轻量。 |
| 4 | `exam_info.confirm_status` 单字段同时表达"来源核验"与"用户确认"，会让甲用户的确认变成乙用户的确认 | v2 拆开两层：① 缓存表 `exam_info.source_status`（PENDING/VERIFIED/REJECTED）跨用户复用；② 当前会话的接纳状态存在 `plan_chat_session.exam_profile_json` 内的 `subjects[].accepted` 标志，每会话独立。 |
| 5 | 把搜索摘要直接喂 LLM 当事实用 | v2 把搜索结果先标**来源类型**（官方目录/招生信息网站/未知）与**招生年度匹配度**，匹配不到官方目录的候选标"UNVERIFIED"，禁止进入 VERIFIED 缓存。 |
| 6 | `exam_type_config.subject_template` 把科目当确定事实存 | v2 字段改名 `subject_suggestion`，UI 明确标注"仅供参考，请以官方公告为准"。R1 该表内仅存字段定义与提示词链接，不存"确定考试信息"。 |
| 7 | R1 范围包含联网缓存但又称 R1 不联网，自相矛盾 | v2 R1 严格只做**分类与分流骨架**：四类入口、字段收集、手动输入科目兜底、ASSESS 升级为条件式提问。`exam_info` 缓存表与 `WebSearchGateway` 推到 R2。 |
| 8 | v1 用的阶段名 ZERO_BASE/TASK_BASIC/PREVIEW/CONFIRM/EXAM_DATE/WEEKLY_HOURS 在代码里全不存在 | v2 全部用代码真实枚举名：`IDLE/GOAL_TYPE/GOAL_DETAIL/SUBJECT_INFER/SUBJECT_CONFIRM/DEADLINE/HABIT/ASSESS/MATERIAL/SUMMARY_CONFIRM/GENERATING`。 |
| 9 | v1 提示词让 LLM 抽摘要落 source_url，原始页面证据消失 | v2 提示词要求保留原始网页链接 + 页面标题 + 抽取时间，UI 支持"查看证据"打开原始链接。 |

### 0.5 v2 → v2.1 的三处修正（据用户 2026-11-12 复审）

| # | v2 问题 | v2.1 修正 | 落点 |
|---|---------|-----------|------|
| 10 | §11 R2 写"落 PENDING → 用户接纳转 VERIFIED"，把"来源核验"与"用户接纳"重新混成一个状态，与 §0/§1 两层模型自相矛盾 | **source_status 仅表示来源核验结果**，只有核验流水线（来源类型 + 年度匹配 + 证据链完整）判定通过才可标 VERIFIED；用户接纳只写会话自己的 accepted，不改全局缓存状态；用户确认如需参与审核，另设人工审核动作/记录，不与 source_status 混同 | §4.3、§11 |
| 11 | 对话层新四类枚举与计划生成链路的 EXAM/SKILL 契约未打通：`PlanChatGenerateService.createPlan` 直接透传 goalType 落 `study_plan.goal_type`，`PlanContext.from` 的"非 SKILL 即 EXAM"只是隐式兜底 | 显式定义两个字段职责与**唯一转换函数**：`slots.goalType`（对话分流，POSTGRAD/CIVIL/CERT/OTHER）→ `plan.goalType`（生成器场景，EXAM/SKILL）。POSTGRAD/CIVIL/CERT→EXAM、OTHER→SKILL、旧值 EXAM/SKILL 兜底直通；未知值拒绝生成。转换收敛在 `GoalType.toPlanGoalType()` 一处 | §3.4、§4.4、§7.1 |
| 12 | EXAM_PROFILE 确认卡按钮文案"[确认并进入计划生成]"暗示确认即生成；exam_profile_json 与 subjects 槽位两处数据可能不同步 | 明确：**SUMMARY_CONFIRM 是唯一生成入口**，SUBJECT_CONFIRM/ACCEPT_EXAM_SUBJECTS 只代表"科目列表已确认"；**exam_profile_json.subjects 是权威源，subjects 槽位是供既有生成器消费的投影**；`ChatSlotCodec.validateRequiredSlots`（MaterialHandler/SummaryHandler 共用的必填校验）扩展投影一致性校验 | §3.5、§7.2 |
| 13 | exam_type_config 种子里的科目建议存在被当成权威考试信息使用的风险 | subject_suggestion 统一定性为"**演示用通用模块提示**"；教资做较完整样例（学段硬编码映射），其余证书 R1 只做类别识别 + 必要信息收集 + 手动确认；UI 持续标注"资料未经官方核验" | §4.1、§6、§8 |

### 0.6 v2.1 → v2.2 的四处修正（据用户 2026-11-12 二次复审）

| # | v2.1 问题 | v2.2 修正 | 落点 |
|---|-----------|-----------|------|
| 14 | ASSESS 升级为按科目 JSON，但未说明这些数据如何进入 StudyPlan/PlanContext/提示词；实际生成链路（PlanGenerateService 只从 StudyPlan 行构建上下文，PlanContext 只有单值 baseLevel 占位符，RulePlanGenerator 根本不读 baseLevel）下，bySubject/weakness 收集了也到不了生成器；跳过时默认值容易被误读成用户自评 | 新增 §3.6 数据映射契约：用户有自评时 overall 投影进 plan.base_level；用户不确定/跳过时落系统默认 ZERO（保守从基础内容开始），摘要明确标为系统策略而非用户评价；**bySubject/weakness/passedExams 明确标"已收集、本期不参与生成"**，只在会话与 SUMMARY 展示；RULE 模式不消费 baseLevel，验收不宣称其按基础个性化；R2/R3 接入路径预留但不承诺 | §3.6 |
| 15 | "官方来源 + 年份匹配 + 证据链完整"不足以证明每个提取科目确实出现在页面证据中；只有搜索摘要时也可能被判 VERIFIED | exam_info 加 evidence_excerpt 列：VERIFIED 要求**每个科目**都能在 source_url **正文抓取**的原文片段中定位（科目名/代码出现在 excerpt 内）；只有搜索摘要、无法取得正文 → 保持 PENDING，不进 VERIFIED 缓存 | §4.3、§11 |
| 16 | 自由文本"关键词命中即直接分类"存在否定/并列误判（如"我不考研，想学吉他"会命中考研规则） | 关键词命中后**不再直接落库**，先展示识别结果确认卡（用户确认或改选）；句中含否定词且命中关键词、或并列目标 → 升级走 LLM 候选而非规则直落；否定/并列用例进单测 | §3.2 |
| 17 | 旧会话"行为不变"只靠枚举映射单测覆盖，无端到端回归；验收未区分教资样例与其余证书配置条目 | 验收新增两类回归用例（旧 EXAM/SKILL 会话恢复→生成；旧 baseLevel 单值会话恢复→ASSESS 复读→生成）；验收对象明确为教资完整样例，其余证书条目标"配置就绪、演示提示"不计入完整支持 | §8 |

### 0.7 v2.2 → v2.3 修订（基础水平默认语义）

| 问题 | 修订 | 落点 |
|---|---|---|
| 用户选“不确定/跳过”却被映射为 BASIC，容易被误解为用户自评；RULE 路径不读取 baseLevel，却可能被描述成按基础个性化 | `overall` 保持 null；创建计划时显式写系统默认 `ZERO`，定义为“保守地从基础内容开始安排”，不代表用户自评零基础。LLM 路径通过既有 `{baseLevel}` 消费该值；RULE 路径不读取它，验收/演示不宣称 RULE 按基础调整。SUMMARY 使用系统默认文案 | §3.6、§7.2、§8、§9 |

### 0.8 v2.4 → v2.5 修订（按目标类型收集基础）

| 问题 | 修订 | 落点 |
|---|---|---|
| v2.4 为避免收集到的数据无法进入生成器，暂时取消按科目基础收集；用户最新明确希望“收集按科目基础，ASSESS 按目标类型条件式提问” | 恢复 R1 的按目标类型收集：POSTGRAD/CIVIL/CERT 按已确认科目收集逐科基础，OTHER 收集总体基础；可选记录 weakness/passedExams。按科目详情先存于会话并展示，不宣称已参与生成；仅 overall 延续既有 plan.base_level 映射 | §3.2、§3.6、§6、§8、§9、§13 |

---

## 1. 已确认的核心决策（更新版）

| # | 决策点 | 选择 | 来源 |
|---|--------|------|------|
| 1 | 联网搜索 API | Tavily 为 R2 首选；Bing Search API 已于 2025-08-11 退役，不考虑；SerpApi 备选。R1 不接网、不需要 key | 用户决策（v1 反馈） |
| 2 | 适配层 | `WebSearchGateway` 接口隔离，业务代码不直依赖 Tavily SDK；API key 走环境配置 | 用户决策 |
| 3 | 缓存状态模型 | 拆"来源核验"与"当前用户确认"两层：来源核验可跨会话复用；每个新会话仍要展示依据并让用户确认是否适用本院校/学院/专业/年份。年度刷新由人工 review 触发，不写自动失效任务 | 用户决策 |
| 4 | 新旧衔接 | 扩展现有 `GOAL_TYPE`、`ASSESS` 两阶段；新增 `EXAM_PROFILE` 阶段；不新增 `GOAL_ROUTE`/`USER_PROFILE` | v2 修订 |
| 5 | 目标分类权威源 | 用户点卡片 → 直接落 `goalType`，不调 LLM；自由文本且关键词未命中 → LLM 给出候选分类，用户二次确认。**用户的明确选择是权威输入** | 用户决策 |
| 6 | 用户基础收集 | 扩展 `ASSESS` 阶段为按目标类型条件式提问；不让 LLM 从 `weeklyHours` 推断基础；用户可选"不确定"或跳过 | 用户决策 |

---

## 2. 现有代码的阶段链（事实陈述）

代码实际状态机（`PlanChatStateMachine.java`）：

```
IDLE → GOAL_TYPE → GOAL_DETAIL → SUBJECT_INFER → SUBJECT_CONFIRM
    → DEADLINE → HABIT → ASSESS → MATERIAL → SUMMARY_CONFIRM → GENERATING
```

阶段语义与 slot 映射（`ChatSlotCodec.java`）：

| 阶段 | 收集 slot | 是否调 LLM | handler |
|------|-----------|-----------|---------|
| GOAL_TYPE | goalType, goalTypeLabel | 否（关键词规则） | GoalTypeHandler |
| GOAL_DETAIL | goalDetail, title | 是 | GoalDetailHandler（含科目推断） |
| SUBJECT_INFER | （瞬时，不落库，仅作旧数据自愈）| — | SubjectInferHandler |
| SUBJECT_CONFIRM | subjects | 否（用户确认）| SubjectConfirmHandler |
| DEADLINE | deadline | 否（确定性日期解析）| DeadlineHandler |
| HABIT | weeklyHours | 否（数值校验） | HabitHandler |
| ASSESS | baseLevel | 否（关键词映射）| AssessHandler |
| MATERIAL | referenceMaterial | 否 | MaterialHandler |
| SUMMARY_CONFIRM | _returnSummary | 否 | SummaryHandler |

现有 GoalTypeHandler 规则只区分 EXAM/SKILL 两类。现有 ASSESS 仅给 ZERO/BASIC/INTERMEDIATE/ADVANCED 四选项，与目标类型无关。

---

## 3. 新链路设计

### 3.1 状态机扩展

```
IDLE → GOAL_TYPE → GOAL_DETAIL → EXAM_PROFILE → SUBJECT_CONFIRM
                                                    ↑
                                  SUBJECT_INFER ────┘ （旧自愈路，仍保留）
                    ↓
                DEADLINE → HABIT → ASSESS → MATERIAL → SUMMARY_CONFIRM → GENERATING
```

**改动最小化原则**：

- `GOAL_TYPE`、`GOAL_DETAIL`、`SUBJECT_CONFIRM`、`DEADLINE`、`HABIT`、`ASSESS`、`MATERIAL`、`SUMMARY_CONFIRM`、`GENERATING` 全部保留。
- 仅新增 `EXAM_PROFILE`，并改造 `FORWARD` 表：

```java
FORWARD.put(GOAL_DETAIL,   EnumSet.of(ChatStage.EXAM_PROFILE, ChatStage.SUBJECT_CONFIRM));  // 旧: EnumSet.of(SUBJECT_INFER, SUBJECT_CONFIRM)
FORWARD.put(EXAM_PROFILE,   EnumSet.of(ChatStage.SUBJECT_CONFIRM));
// 其余 FORWARD 行不动
```

- `SUBJECT_INFER` 保留为"瞬时自愈阶段"——只用于旧会话数据补救，新链路不主动进。`SubjectInferHandler` 仍存在。
- `OTHER` 类型在 `GOAL_DETAIL` 收完详情后直接 → `SUBJECT_CONFIRM`，跳过 `EXAM_PROFILE`。状态机允许（FORWARD 上 GOAL_DETAIL → SUBJECT_CONFIRM 直连保留）。

### 3.2 各阶段职责细化

#### GOAL_TYPE 阶段（扩展，不新增）

```java
public static final String GT_POSTGRAD = "POSTGRAD"; // 考研
public static final String GT_CIVIL     = "CIVIL";     // 考公
public static final String GT_CERT      = "CERT";       // 资格证书
public static final String GT_OTHER     = "OTHER";     // 其他
```

新规则（替换 RULES）：

```java
private static final List<Rule> KEYWORD_RULES = List.of(
    new Rule(Pattern.compile("考研|读研|保研|硕士|专升本"),                GT_POSTGRAD, "考研"),
    new Rule(Pattern.compile("考公|公务员|事业单位|选调|国考|省考"),     GT_CIVIL,     "考公"),
    new Rule(Pattern.compile("教资|教师资格|四六级|普通话|计算机二级|软考|软件测评|法考|CPA|CFA"), GT_CERT,     "资格证书"),
    new Rule(Pattern.compile("技能|吉他|钢琴|编程|健身|写作|口语|摄影|绘画"), GT_OTHER,     "其他学习目标")
);
```

**前端流程**（v2.2 修订第 3 条）：

1. 用户首次进入 → 直接展示四类卡片（POSTGRAD/CIVIL/CERT/OTHER）。
2. 用户点卡片 → 发送 `opKind=SET_GOAL_TYPE`，payload `{goalType: "POSTGRAD"}`，**完全不调 LLM、不再二次确认**（用户点选本身即权威输入）。
3. 用户输入自由文本：
   - 关键词命中 → **不直接落库**，先返回识别结果确认卡（"识别为：考研，[确认] [改选其他]"），用户确认后落 goalType 进 GOAL_DETAIL。一次点击的成本换掉否定/并列误判的返工成本。
   - **否定升级规则**：命中关键词但句中出现否定词（不/不想/不再/别/除了/放弃…）→ 视为规则不可信，升级走 LLM 候选分类，不给出规则直落建议。
   - **并列升级规则**：命中 ≥2 个不同类别的关键词（"考研和吉他都想学"）→ 升级走 LLM 候选 + 用户点选，规则不裁决。
   - 关键词未命中 → 调 LLM 给出 1~3 个候选分类 + confidence，前端展示候选卡片让用户二次确认；confidence < 0.6 时强制走二次确认。
   - 否定/并列升级与未命中共用同一确认卡组件（GOAL_TYPE_SUGGEST），区别仅在候选来源（规则识别 / LLM）。
4. 用户在 SUMMARY 中改 GOAL_TYPE → 走 GOAL_TYPE 阶段（已有 `editing` 分支保留）。

否定/并列误判场景不追求 NLU 正确率——确认卡是统一兜底：规则/LLM 判错了用户改选即可，系统承诺的是"误判可被用户一次点击纠正 + 不会被静默落库"。对应单测见 §9（GoalTypeHandlerTest 否定、并列、纯肯定三组用例）。

**ChatSlotCodec.GOAL_TYPE 允许值**改为四类枚举（POSTGRAD/CIVIL/CERT/OTHER）。旧值兼容**不跑迁移脚本、不在读取时改写**：decode 保留 EXAM/SKILL 旧值原样读入（仅不再新写入），旧会话在 GOAL_TYPE 阶段收到"可重选更精确分类"提示；用户不重选也能走完全链（plan.goalType 映射对旧值兜底直通，见 §3.4）。理由：v2 曾写"EXAM → OTHER"，但旧会话若沉降 OTHER 后继续生成，plan.goalType 会从 EXAM 变 SKILL，下游模板/校验跟着变——改值反而破坏旧会话行为。

#### GOAL_DETAIL 阶段（语义细化，签名不变）

旧语义：抽取目标详情 + 推断科目。
新语义：
- POSTGRAD/CIVIL/CERT：抽取目标详情（院校/考试类型/学段等），**不再调 LLM 推断科目**（科目交给 EXAM_PROFILE）。
- OTHER：原行为不变，仍由 LLM 推断科目然后直接进 SUBJECT_CONFIRM。

GoalDetailHandler 改动：在 `inferSubjects` 之前加 goalType 分支。仅 `GT_OTHER` 走旧路径；其余三类改 `EXAM_PROFILE`：

```java
if (turn.editing() && ChatSlotCodec.hasSlot(turn.slots(), ChatSlotCodec.SUBJECTS)) {
    turn.stage(ChatStage.SUMMARY_CONFIRM);
    return;
}

String goalType = ChatSlotCodec.goalType(turn.slots());
if (GT_OTHER.equals(goalType)) {
    inferSubjects(turn, detail);   // 旧路径
    return;
}
turn.stage(ChatStage.EXAM_PROFILE);   // 新路径
turn.say(StageTexts.examProfileAsk(goalType));
```

GOAL_DETAIL 的 LLM 调用仍是单次场景（参与点②），契合现有 P1-2 风险——本方案 R1 落地时一并修复 P1-2：把 `extractGoalDetail` 拆成"先抽详情（响应回前端）"+"后续动作"，第一阶段内不再隐式跑科目推断，前端超时压力消失。

#### EXAM_PROFILE 阶段（新增）

分支处理（按 goalType）：

| goalType | 收集字段 | 候选科目来源 | 用户接纳载体 |
|----------|----------|-----------|------------|
| POSTGRAD | school / college / major / enrollYear | R1：用户手动输入科目列表<br>R2：联网搜索后整理候选，展示待用户接纳 | exam_profile_json.subjects[] |
| CIVIL | examSubtype(NATIONAL/PROVINCIAL/SELECTION) / region / enrollYear / positionDirection | exam_type_config.subject_suggestion 提示（如"行测、申论"），UI 明确标"仅供参考，以官方公告为准" | 同上 |
| CERT | examCode(CERT_TEACHER/CET_4/...) / stage（教资用） | exam_type_config.subject_suggestion 提示；教资按学段硬编码映射 | 同上 |
| OTHER | — | — | — |

**完整流程**（POSTGRAD R1 兜底版）：

```
GOAL_DETAIL → 落 goalDetail/title → 进 EXAM_PROFILE
   ↓
ExamProfileHandler.handle():
   - 若 exam_profile_json 内 4 字段尚未齐全 → 返回 ChatView.askExamProfile
     （文案："请告诉我：①目标院校 ②学院/专业 ③报考年份 (yyyymm)"）
   - 字段齐了但 subjects 空 → 返回 ChatView.examProfileManual
     （文案："请按「政治｜英语一｜数学一｜专业课」格式输入初试科目，可写多行；匹配不到官方目录时由你确认"）
   - 用户提交 subjects → 写入 exam_profile_json.subjects[]（accepted=false）
   - 返回 ChatView.examProfileConfirmCard，展示科目 + 操作按钮：
     [确认科目并继续] [修改] [取消]
     （按钮文案不得出现"生成"字样——本确认只代表科目列表已确认，
      生成入口唯一在 SUMMARY_CONFIRM，见 §3.5）
```

**ACCEPT_EXAM_SUBJECTS 的语义边界**（v2.1 明确）：
- 动作效果 = 把 exam_profile_json.subjects[].accepted 置 true，**并把确认过的科目投影到 subjects 槽位**（唯一合法投影时机），然后流转 SUBJECT_CONFIRM。
- 不触发生成、不写 exam_info 缓存、不改任何全局状态。

**ChatView 新增 kind**：
- `EXAM_PROFILE_INPUT`：字段输入卡（动态字段表 + 提交按钮）。
- `EXAM_PROFILE_CONFIRM`：候选科目确认卡（含科目列表、操作按钮、来源标注 R2 才会出现）。

**ChatConfirmOps 新增 opKind**：
- `SET_EXAM_FIELD`：更新某个字段（如 school）。
- `ACCEPT_EXAM_SUBJECTS`：把 exam_profile_json.subjects[].accepted 全置 true，并把科目列表投影到 subjects 槽位（见 §3.5 投影规则），进入 SUBJECT_CONFIRM。
- `EDIT_EXAM_SUBJECTS`：清空 exam_profile_json.subjects 与 subjects 槽位投影，回输入态。
- `REJECT_EXAM_SUBJECTS`：清空 subjects，回输入态。
- `SUBMIT_ASSESSMENT`：提交 ASSESS 结构化数据 `{overall, bySubject, weakness, passedExams, skipped}`；服务端校验 goalType 与已确认科目后写入 `slots.baseLevel`。OTHER 可沿用已有总体档位操作。
- R2 才会新增 `RESEARCH_MORE`。

**OTHER 分支跳过**：PlanChatStateMachine 已允许 `GOAL_DETAIL → SUBJECT_CONFIRM` 直转，GoalDetailHandler 直接 `turn.stage(ChatStage.SUBJECT_CONFIRM)`。

#### ASSESS 阶段（R1 按目标类型条件式收集）

用户按科目进行基础自评是 R1 收集范围。**收集与生成消费分开**：overall 沿现有生成器路径消费；bySubject/weakness/passedExams 本期存入会话并在摘要展示，但不进入生成上下文，界面须明确说明。

**目标类型分流**：
- OTHER：保留现有总体四档（ZERO/BASIC/INTERMEDIATE/ADVANCED）与跳过选项。
- POSTGRAD/CIVIL/CERT：按已确认科目展示每科四档自评及“不确定”；总体档位可选，另提供可选的薄弱项和已通过考试说明。
- 所有分支均可跳过；overall 未提供时保持 null，不伪装成用户自评。

**数据与行为**：
1. `slots.baseLevel` 使用版本化 JSON：`{schema:1, overall, bySubject, weakness, passedExams}`。旧会话单值字符串按 `overall` 解码，`bySubject` 等为空。
2. 自然语言填写可经 `CHAT_ASSESS_PARSED` 解析；用户在控件中的明确选择优先于模型解析结果，解析失败保留原槽位并提示用户手动选择。
3. 用户跳过 overall → slots 中 overall 保持 null；计划创建时显式写 `plan.base_level="ZERO"`，SUMMARY 显示“未提供基础水平，系统将从基础内容开始安排”。这是系统保守默认，不代表用户自评零基础。
4. LLM 生成路径沿 `{baseLevel}` 使用 overall 或系统默认 ZERO；RULE 生成器不读取 baseLevel，也不宣称按基础水平个性化。
5. bySubject/weakness/passedExams 保存在会话 slots 并显示于摘要，R1 不传入 PlanContext、不写入 study_plan、不声称参与生成；后续接入生成器消费另行评审。
6. 旧 EXAM/SKILL 会话或没有已确认科目列表的旧会话，不因 ASSESS 升级而卡住：保留旧总体基础读写路径，`bySubject` 为空；用户可跳过或自愿补充，不要求重新录入目标科目。

**ChatStage.ASSESS 流转**：不动，仍 → MATERIAL。

### 3.3 状态转换对照表（最终态）

| 当前 | 输入 | 下一步 |
|------|------|--------|
| IDLE | 任意 | GOAL_TYPE |
| GOAL_TYPE | 卡片点选 | GOAL_DETAIL |
| GOAL_TYPE | 关键词命中 → 识别确认卡上用户确认 | GOAL_DETAIL |
| GOAL_TYPE | 未命中 / 否定 / 并列 → LLM 候选 + 用户确认 | GOAL_DETAIL |
| GOAL_DETAIL | goalType=POSTGRAD/CIVIL/CERT | EXAM_PROFILE |
| GOAL_DETAIL | goalType=OTHER | SUBJECT_CONFIRM（旧路径） |
| EXAM_PROFILE | ACCEPT_EXAM_SUBJECTS | SUBJECT_CONFIRM |
| SUBJECT_CONFIRM | 确认 | DEADLINE |
| DEADLINE | 日期 | HABIT |
| HABIT | 时长 | ASSESS |
| ASSESS | 基础 | MATERIAL |
| MATERIAL | 教材 | SUMMARY_CONFIRM |
| SUMMARY_CONFIRM | 修改 | 任意已收阶段（含 EXAM_PROFILE） |
| SUMMARY_CONFIRM | 确认生成 | GENERATING |

**SUMMARY_CONFIRM 回跳兼容**：当 `editing=true` 且 slots 里已有 subjects 时，EXAM_PROFILE 直接复读现有 exam_profile_json，不重新搜索。R2 必须确认此回跳逻辑不重新触发联网。

### 3.4 goalType 双字段职责与映射（v2.1 新增）

**现状事实**（代码核对，2026-11-12）：

- `PlanChatGenerateService.createPlan:191`：`plan.setGoalType(ChatSlotCodec.goalType(slots))` —— **直接透传对话层 goalType 落 `study_plan.goal_type`**。
- `PlanContext.from:42-43`：`scene = goalType=="SKILL" ? "SKILL" : "EXAM"` —— 对新枚举是"非 SKILL 一律 EXAM"的**隐式兜底**，恰好让 POSTGRAD 走了 EXAM 分支，但这是巧合不是契约。
- `ChatConfirmOps.setGoalType:45`、`ChatSlotCodec.decode` GOAL_TYPE 分支（115 行）、`putGoalType`（241 行）三处白名单均只认 EXAM/SKILL——新枚举若直接写入会被 400 拦下或被 `putGoalType` 静默归一化为 EXAM。
- `study_plan.goal_type` 列为 VARCHAR(20) 无 CHECK 约束，存 POSTGRAD 不会报错，但下游（`LlmPlanGenerator` 的 `promptService.loadActive(ctx.scene())` 提示词模板按场景路由、`PlanRuleValidator` 的 SKILL 场景时长阈值、`RulePlanGenerator` 的 SKILL_PHASES）全部只认 EXAM/SKILL。

**字段职责定义**：

| 字段 | 层 | 取值 | 消费方 |
|------|----|------|--------|
| `slots.goalType` | 对话层分流类型 | POSTGRAD / CIVIL / CERT / OTHER（读兼容旧值 EXAM / SKILL） | 状态机分流、EXAM_PROFILE 字段路由、ASSESS 提问策略 |
| `plan.goalType`（study_plan.goal_type / PlanContext.scene） | 生成器场景 | EXAM / SKILL | RulePlanGenerator、LlmPlanGenerator、PlanRuleValidator、prompt_template 路由 |

**唯一转换函数**（收敛在一处，禁止散落 if-else）：

```java
// com.timeplanner.plan.chat.enums.GoalType
/** 对话分流类型 → 计划生成器场景。唯一合法转换点，createPlan 落库前调用。 */
public String toPlanGoalType() {
    return switch (this) {
        case POSTGRAD, CIVIL, CERT, EXAM -> "EXAM";   // 三类考试 + 旧值 EXAM 兜底
        case OTHER, SKILL                 -> "SKILL";  // 技能类 + 旧值 SKILL 兜底
    };
}

/** 未知/空值不允许静默猜测：解析失败即抛 ChatApiException(400)，会话停留在 SUMMARY_CONFIRM。 */
public static GoalType parse(String code) { ... }
```

**映射规则**：

| slots.goalType | plan.goalType | 说明 |
|----------------|---------------|------|
| POSTGRAD / CIVIL / CERT | EXAM | 考试类统一走应试场景（模板/校验/提示词），细分信息在 exam_profile_json 内 |
| OTHER | SKILL | 技能类走 SKILL 场景（沿用旧 SKILL 行为） |
| EXAM（旧值，仅读取兼容） | EXAM | 旧会话不重选也能生成，行为不变 |
| SKILL（旧值，仅读取兼容） | SKILL | 同上 |
| null / 未知值 | 拒绝生成（400） | 不猜测、不默认 |

**改造点**：
- `PlanChatGenerateService.createPlan` 第 191 行改为 `plan.setGoalType(GoalType.parse(ChatSlotCodec.goalType(slots)).toPlanGoalType())`。
- `PlanContext.from` 的隐式归一**保留不动**作为第二道防线（落库值此时已必然是 EXAM/SKILL）。
- `ChatConfirmOps.setGoalType` 与 `ChatSlotCodec.putGoalType` 的白名单同步升级为新四类（putGoalType 删掉"非 SKILL 即 EXAM"的静默归一，改为按 GoalType.parse 校验）。
- **禁止**把 POSTGRAD/CIVIL/CERT/OTHER 直接写入 `study_plan.goal_type`。

### 3.5 生成入口对齐与科目投影规则（v2.1 新增）

**生成入口唯一性**：`SUMMARY_CONFIRM → GENERATING` 是唯一生成入口（现状即如此，SummaryHandler 确认后触发 PlanChatGenerateService）。EXAM_PROFILE 的 ACCEPT 与 SUBJECT_CONFIRM 的确认**都只代表"科目列表已确认"**，流转下一阶段，不触发任何生成调用。前端按钮文案统一用"确认科目并继续"，禁用"确认并生成"类措辞。

**科目数据模型：一源一投影**：

- **权威源**：`plan_chat_session.exam_profile_json.subjects[]`（含 accepted / sourceStatus / 来源字段）。EXAM_PROFILE 阶段的一切编辑（手动输入、ACCEPT、EDIT、REJECT）只操作这里。
- **投影**：`slots.subjects`（List\<String\>，供既有 SubjectConfirmHandler 展示与 PlanChatGenerateService.createPlan 消费——`plan.setSubjects(ChatSlotCodec.subjects(slots))`，195 行）。
- **投影的唯一写入时机**：`ACCEPT_EXAM_SUBJECTS`（accepted 置 true 后把科目名列表写入 subjects 槽位）与 `EDIT_EXAM_SUBJECTS / REJECT_EXAM_SUBJECTS`（同步清空两处）。其他任何路径不得单独改写 subjects 槽位。

**生成前一致性校验**（挂在现有统一必填校验上）：

- 位置：`ChatSlotCodec.validateRequiredSlots`（MaterialHandler:42 与 SummaryHandler:44 共用，是 SUMMARY_CONFIRM 前的最后闸门）。
- 规则：当会话存在 exam_profile_json 且其 subjects 非空时，校验 `slots.subjects` 投影与 `exam_profile_json.subjects[]` 中 accepted=true 的科目名集合**完全一致**（有序、同名）。
- 不一致的处理：返回 missing 提示"科目资料已变更，请重新确认科目"，阶段回退 SUBJECT_CONFIRM（借既有 GOTO_SLOT 机制），**不进入 GENERATING**——宁可多一轮确认，不可两处数据带病生成。
- 旧会话（无 exam_profile_json）：规则不生效，subjects 槽位自身仍为必填，行为不变。

**SUMMARY 回跳编辑的同步**：SUMMARY_CONFIRM → 编辑科目时，若会话存在 exam_profile_json，回跳目标是 EXAM_PROFILE（改权威源后再投影）；仅旧会话/OTHER 类型走 SUBJECT_INFER 旧路。两条路都不会出现"只改了投影没改权威源"的中间态。

### 3.6 ASSESS 按科目基础的数据映射与生成消费契约（v2.2 引入，v2.5 修订）

**现状事实**（代码核对，2026-11-12）：

- `study_plan.base_level`：VARCHAR(20) **NOT NULL DEFAULT 'BASIC'**，单值列（ZERO/BASIC/INTERMEDIATE/ADVANCED）。
- 异步生成 `PlanGenerateService` **只从 StudyPlan 行构建 PlanContext，不读 chat session slots**——会话里收集的任何 JSON 都不会自动到达生成器。
- `PlanContext.toMap()` 只有单值 `{baseLevel}` 占位符，经 `prompt_template` 渲染进 LLM 提示词。
- `RulePlanGenerator` **完全不消费 baseLevel**（只读 scene/daysLeft/subjects/budgetMinutes）；即"基础水平影响计划"目前只存在于 LLM 生成路径。

**数据分层与流向**（v2.5：R1 收集按科目资料，但只将总体档位投影给既有生成器）：

| 数据 | 存放 | R1 是否参与生成 | 说明 |
|------|------|----------------|------|
| 用户明确选择的 `overall`（四选项单值） | slots.baseLevel（单值字符串）+ **投影到 plan.base_level 单值列** | **LLM 路径消费**（沿既有 `{baseLevel}` 路径；RULE 不读取） | 唯一落库投影；保留用户选择的 ZERO/BASIC/INTERMEDIATE/ADVANCED |
| `overall=null`（不确定/跳过） | slots.baseLevel 保持 null；plan.base_level 写系统默认 `ZERO` | **LLM 路径按保守起步档消费**；RULE 不读取 | ZERO 是系统策略，不代表用户自评为零基础；摘要显示"未提供基础水平，系统将从基础内容开始安排" |
| `bySubject` | slots.baseLevel（会话内 JSON） | **否——R1 收集但不进入生成** | ASSESS 按目标类型展示并收集；摘要可见；不进 StudyPlan/PlanContext/提示词 |
| `weakness` / `passedExams` | slots.baseLevel（会话内 JSON） | **否——R1 收集但不进入生成** | 可选文本；摘要可见；不进 StudyPlan/PlanContext/提示词 |

**契约要点**（v2.5）：

1. **R1 生成链路最小映射改动**：PlanContext、PlanGenerateService、两个生成器的结构不扩展；创建计划时，明确自评的 overall 写入 `plan.base_level`，null 写系统默认 `ZERO`。EXAM_PLAN 提示词须明确 ZERO 表示从基础知识/基本概念开始安排；若现有模板没有这条语义，R1 更新模板种子与当前生效模板。LLM 路径沿既有 `{baseLevel}` 提示词执行；RULE 路径不消费该值，因此不得声称 RULE 计划按用户基础水平个性化。R1 仅对 LLM 路径主张使用用户明确自评的基础水平或 ZERO 系统默认策略。
2. **UI 如实标注**：用户跳过 overall 时，摘要显示"未提供基础水平，系统将从基础内容开始安排"，不得显示成用户选择了 ZERO。
3. **旧单值兼容**：旧会话 slots.baseLevel 为单值字符串 → 读侧按 `{schema:1, overall:旧值, bySubject:{}, weakness:null, passedExams:[]}` 兼容读取；ASSESS 展示旧总体档，不强制补填。
4. **后续生成器接入**：bySubject/weakness/passedExams 何时进入 PlanContext、prompt_template 或 RULE 排程，另立设计与验收；R1 不因已收集就声称生成器已使用。

**单测锚点**（进 §9 测试清单）：JSON 与旧单值解码；明确 overall→同值单值；overall=null→系统默认 `ZERO` 且槽位仍为 null；bySubject/weakness/passedExams 保留在会话与 SUMMARY、未进入生成上下文；RULE 路径不宣称消费 baseLevel。

---

### 3.7 按科目基础进入生成器（后续预留）

R1 已按目标类型条件式收集基础档案：考试类目标收集 `bySubject`，并可填写 `weakness` / `passedExams`；OTHER 收集总体基础 `overall`。这些数据在 R1 只保存在会话并显示于 SUMMARY，除 `overall` 按 §3.6 投影到 `plan.base_level` 外，其余字段不进入计划生成上下文。**收集成功不等于生成器已使用**，UI 与答辩演示须如实说明这一点。

后续若要让按科目档案影响计划，需单独评审数据持久化、上下文契约、提示词、RULE 策略及验收案例。建议至少满足以下条件后再启动：

1. 明确哪些生成模式消费 `bySubject`、`weakness`、`passedExams`，且 LLM 与 RULE 的行为差异有清晰说明；
2. `study_plan` 详情字段或等效持久化方案完成 DDL 与兼容性评审；
3. PlanContext / 提示词的数据契约、隐私展示和计划质量验收案例齐备；
4. R1 会话槽位 schema 与旧会话兼容策略通过回归验证。

实现路径届时再确定，不预先承诺一定新增 `base_level_detail` 列，也不预先承诺 RULE 弱科加权。

---

## 4. 数据模型

### 4.1 exam_type_config 配置表（R1 落地，简化版）

字段名修订（subject_template → subject_suggestion）：

```sql
CREATE TABLE exam_type_config (
  id                   BIGINT       NOT NULL AUTO_INCREMENT,
  target_type          VARCHAR(16)  NOT NULL COMMENT 'POSTGRAD/CIVIL/CERT',
  exam_code            VARCHAR(32)  NOT NULL COMMENT 'POSTGRAD_DEFAULT / CIVIL_NATIONAL / CERT_TEACHER ...',
  display_name         VARCHAR(64)  NOT NULL,
  required_fields      JSON         NOT NULL COMMENT '必填字段列表，如 ["school","major","enrollYear"]',
  optional_fields      JSON                  COMMENT '可选字段',
  subject_suggestion   JSON                  COMMENT '常见科目提示，UI 标注"仅供参考，请以官方公告为准"',
  prompt_template_code VARCHAR(64)           COMMENT '关联 prompt_template.code',
  sort_order           INT          NOT NULL DEFAULT 0,
  is_active            TINYINT      NOT NULL DEFAULT 1,
  created_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_exam_code (exam_code),
  KEY idx_target_type (target_type, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试信息配置（字段定义，非确定信息）';
```

**R1 种子**（subject_suggestion 字段都标注"仅供参考"）：

| exam_code | display_name | required_fields | subject_suggestion |
|------------|--------------|-----------------|-------------------|
| POSTGRAD_DEFAULT | 考研 | ["school","college","major","enrollYear"] | null（R2 联网查） |
| CIVIL_NATIONAL | 国家公务员考试 | ["region","positionDirection"] | ["行测","申论"]（仅供参考，以官方公告为准） |
| CIVIL_PROVINCIAL | 省级公务员考试 | ["region","positionDirection"] | ["行测","申论"]（仅供参考，以官方公告为准） |
| CIVIL_SELECTION | 选调生 | ["region","positionDirection"] | ["行测","申论","综合知识"]（仅供参考，以官方公告为准） |
| CERT_TEACHER | 教师资格证 | ["stage"] | null（按学段硬编码映射） |
| CET_4 | 英语四级 | [] | ["听力","阅读","写作","翻译"]（仅供参考，以官方公告为准） |
| CET_6 | 英语六级 | [] | ["听力","阅读","写作","翻译"]（仅供参考，以官方公告为准） |
| PSC | 普通话水平测试 | [] | ["读单字","读词语","朗读短文","命题说话"]（仅供参考，以官方公告为准） |
| NCRE_2 | 计算机二级 | [] | ["MS Office","C 语言","Python","Java"]（仅供参考，以官方公告为准） |
| SOFT_TESTER | 软件测评师 | [] | ["基础知识","应用技术"]（仅供参考，以官方公告为准） |
| LEGAL_EXAM | 法律职业资格考试 | [] | ["客观题一","客观题二","主观题"]（仅供参考，以官方公告为准） |

R1 R2 切换前，前端必须对来自 subject_suggestion 的内容统一显示"仅供参考，请以官方公告为准"标注。

**subject_suggestion 的定性（v2.1 明确）**：R1 种子中的全部科目建议均属**演示用通用模块提示**，不是核实过的考试信息。不得在 UI、提示词或文档中把它包装成"该考试的考试科目"，只能作为"常见科目提示"引导用户手动确认。证书种子的落地深度分级：

| 深度 | 证书 | R1 行为 |
|------|------|---------|
| 较完整样例 | 教资（CERT_TEACHER） | 类别识别 + 学段收集 + 学段→科目硬编码映射建议 + 用户确认（作为 CIVIL/CERT 类流程的完整演示模板） |
| 仅类别识别 + 信息收集 | CET_4/CET_6/PSC/NCRE_2/SOFT_TESTER/LEGAL_EXAM 等 | 类别识别 + 必要字段收集 + subject_suggestion 通用提示（仅供演示）+ **手动输入科目为主路径**，确认后方可用于生成 |

CIVIL 三子类（国考/省考/选调）同第二档：subject_suggestion 的"行测/申论"等作为提示展示，科目以用户手动确认的为准。

### 4.2 plan_chat_session 表加字段（R1 落地）

```sql
ALTER TABLE plan_chat_session
  ADD COLUMN exam_profile_json JSON COMMENT 'EXAM_PROFILE 收集结果（目标院校/学段、科目接纳状态）';
```

**不再加 goal_type 字段**——已有 slot `goalType` 在 slots JSON 内，避免冗余。

**exam_profile_json 结构**（考研 R1 兜底版）：

```json
{
  "schema": 1,
  "goalType": "POSTGRAD",
  "fields": {
    "school": "深圳大学",
    "college": "计算机与软件学院",
    "major": "计算机科学与技术",
    "enrollYear": 2027
  },
  "subjects": [
    {"code":"101","name":"思想政治理论","sourceUrl":null,"sourceTitle":null,"queriedAt":null,"sourceStatus":"UNVERIFIED","accepted":true},
    {"code":"201","name":"英语一","sourceUrl":null,"sourceTitle":null,"queriedAt":null,"sourceStatus":"UNVERIFIED","accepted":true},
    {"code":"301","name":"数学一","sourceUrl":null,"sourceTitle":null,"queriedAt":null,"sourceStatus":"UNVERIFIED","accepted":true},
    {"code":"8XX","name":"数据结构","sourceUrl":null,"sourceTitle":null,"queriedAt":null,"sourceStatus":"UNVERIFIED","accepted":true}
  ],
  "sourceSummary": "用户手动填写"
}
```

R1 只用 USER_MANUAL 一种来源；R2 才会有 WEB_SEARCH_VERIFIED / WEB_SEARCH_UNVERIFIED。

### 4.3 exam_info 缓存表（**R2 落地**，R1 不建）

按用户决策把"来源核验"与"用户接纳"拆成两层。**R1 不需要这张表，只列其结构以便后续讨论**：

```sql
-- R2 才建
CREATE TABLE exam_info (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  target_type     VARCHAR(16)  NOT NULL,
  school          VARCHAR(128),
  college         VARCHAR(128),
  major           VARCHAR(128),
  enroll_year     INT          NOT NULL,
  exam_subtype    VARCHAR(64),
  region          VARCHAR(64),
  subject_code    VARCHAR(32),
  subject_name    VARCHAR(128),
  content_summary TEXT,
  source_url      VARCHAR(512),
  source_title    VARCHAR(256),
  source_type     VARCHAR(32)  NOT NULL COMMENT 'OFFICIAL_CATALOG/OFFICIAL_NOTICE/THIRD_PARTY/UNKNOWN',
  year_match      TINYINT      NOT NULL COMMENT '0=不匹配,1=匹配',
  evidence_excerpt TEXT        COMMENT '科目附近的页面正文原文片段（取证自 source_url 正文抓取，非搜索摘要）',
  source_status   VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT '仅来源核验结果，见下方语义约束',
  queried_at      DATETIME     NOT NULL,
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_exam_info_lookup (target_type, school, major, enroll_year, source_status)
) COMMENT='考试科目信息缓存（仅来源核验状态，跨用户复用）';
```

**source_status 语义约束（v2.1 固定、v2.2 收紧，违反即设计缺陷）**：

1. `source_status` **只表示来源核验结果**，与"当前用户是否接纳"完全无关。PENDING=已入库待核验；VERIFIED=核验流水线判定通过；REJECTED=核验判定不通过（来源不可信/年份不符/证据链缺失）。
2. **VERIFIED 唯一产出路径是核验规则**，须同时满足以下**四**条（v2.2 由三条收紧为四条）：
   - a. source_type ∈ {OFFICIAL_CATALOG, OFFICIAL_NOTICE} 且 year_match=1；
   - b. source_url/source_title 证据完整；
   - c. evidence_excerpt **非空且取自 source_url 的页面正文抓取**（不是搜索结果摘要、不是 LLM 复述）；
   - d. **逐科目原文定位**：每个候选科目（subject_name 或 subject_code）都能在某条 evidence_excerpt 中被字面定位到。"官方页面存在 + 年份对"不等于"这个科目确实在这个页面里"——提取阶段的 LLM 可能拼出页面上没有的科目，必须以 excerpt 比对兜住。
   - **取不到正文（只有搜索摘要/纯链接/页面抓取失败）→ 一律保持 PENDING**，不进入 VERIFIED 缓存；展示时按未核验处理。
   - **用户接纳（accepted=true）在任何情况下都不改变 source_status**——否则未经核验的信息会被甲用户的确认洗白成"已核验"，再跨用户复用给乙用户，这正是两层模型要防的事故。
3. 用户接纳只写**会话自己的** `plan_chat_session.exam_profile_json.subjects[].accepted`，每会话独立。
4. 若希望"用户的确认"参与人工审核（R2 可选项），另设审核载体（如 `exam_info_review` 记录表：review_action / reviewer_note / 指向 exam_info.id 的外键，或后台人工审核动作），与 source_status 字段彻底解耦。R2 设计时单独评审，不预置实现。
5. 缓存复用前置条件：仅 source_status=VERIFIED 的记录可命中缓存直接展示；PENDING/REJECTED 记录可展示但必须带"未核验"警示，且不得作为"已核验事实"注入生成提示词。
6. **可审计性**（v2.2 新增）：evidence_excerpt 随行落库，人工 review 与事后审计可直接对照原文核对科目，不需要重放搜索。核验流水线的判定输入（四条规则各自的布尔结果）写入日志，供"怎么知道它被违反了"回答。

每个会话的"当前用户是否接纳这条候选"存 `plan_chat_session.exam_profile_json.subjects[].accepted`，每会话独立、不跨用户。

### 4.4 study_plan.goal_type 契约（v2.1 新增）

`study_plan.goal_type` 继续只接受 EXAM/SKILL，**不扩列、不改注释、不迁移存量数据**。新四类枚举到 EXAM/SKILL 的转换由 §3.4 的 `GoalType.toPlanGoalType()` 在 `PlanChatGenerateService.createPlan` 落库前完成——对话层的细分信息（POSTGRAD/CIVIL/CERT + exam_profile_json）在生成链路可见，但落库字段保持生成器契约不变。R2/R3 若需要生成器感知细分类型（例如考研专用提示词），应通过 prompt_template 按 scene 升级或扩 PlanContext 字段评审，而不是放宽 study_plan.goal_type 取值。

---

## 5. LLM 提示词设计

所有新提示词种子落到 `prompt_template` 表。

### 5.1 CHAT_GOAL_TYPE_SUGGEST（自由文本 fallback）

> 仅在用户输入自由文本且关键词规则未命中时调用。
> 系统：你是学习目标分类助手。读取用户的开场描述，返回 1~3 个候选分类，格式：
> { "candidates": [ {"goalType":"POSTGRAD|CIVIL|CERT|OTHER", "confidence": 0~1, "reason":"..."} ] }
> 规则：
> 1. 用户的明确点选是权威输入；本提示词只在用户没点选时调用。
> 2. 不允许除枚举值以外的 goalType。
> 3. confidence < 0.6 时由前端强制二次确认，不让模型单方面落库。
> 4. 不允许写候选理由以外的字段。

### 5.2 CHAT_GOAL_DETAIL_V2（细化版）

仅负责抽取目标详情 + 标题建议，**不再调 inferSubjects**。科目推断职责交给 EXAM_PROFILE。

输出 JSON：`{ goalDetail, titleSuggestion, needClarify }`

### 5.3 CHAT_EXAM_PROFILE_ASK（追问用）

> 检查目标信息是否齐全。仅给"缺什么"的提示文本，不允许编造院校/专业/科目。

输入：goalType、当前 fields。
输出：`{ askFields: ["school","major"], hint: "请告诉我..." }`

### 5.4 CHAT_EXAM_PROFILE_EXTRACT（R2 联网整理才用，R1 仅占位）

输入：搜索结果 JSON 数组（含 source_url 正文抓取内容，非仅摘要）。
输出：候选科目列表 + source_url + source_title 必须来自原始搜索结果；**每个科目必须附带 evidence_excerpt（摘自正文原文的片段），且科目名/代码字面出现在该片段内**——无法在正文中定位的科目必须输出 `"locatable": false` 并降级为"建议"，不进入候选。

R1 不调用此提示词，仅 prompt_template 表中保留占位行，与 v1 不同。

### 5.5 CHAT_ASSESS_PARSED（用户基础解析）

仅在用户用自然语言段落描述基础时调用：按会话中已确认的 subject 列表解析 `overall`、`bySubject`、`weakness`、`passedExams`，返回结构化候选，不得创造列表外科目或替用户补全未提及的信息。解析结果先回显给用户确认，只有用户确认提交后才写入 slot；用户点选卡片直接提交时不调用。解析失败或存在无法映射的科目名时保留原槽位并提示用户手动选择/修正。

输出 schema：`{schema:1, overall, bySubject, weakness, passedExams, needsReview}`；字段缺失保持 null/空值，不按模型推断成某个档位。

### 5.6 与现有提示词的关系

- 现有 `CHAT_SUBJECT_INFER` 保留：仅 OTHER 类型走（GoalDetailHandler.inferSubjects 路径）。
- 现有 `CHAT_GOAL_DETAIL` 升级为 `CHAT_GOAL_DETAIL_V2`（version=2，旧版仍可读以兼容旧会话）。
- R1 种子 SQL：`seed_prompt_chat_route_v2.sql` 写入上述 4 条新提示词以及 §5.5 的 `CHAT_ASSESS_PARSED`（CHAT_EXAM_PROFILE_EXTRACT 仅占位）。

---

## 6. 前端 UI

### 6.1 GOAL_TYPE 卡片（view.kind = GOAL_TYPE_CHOICE）

4 个大卡片：考研 / 考公 / 资格证书 / 其他。

- 已用卡片：用户点卡片 → `opKind=SET_GOAL_TYPE`，payload `{goalType: "POSTGRAD"}`。
- 自由文本：用户在输入框输入 → 普通消息发送 → 后端未命中关键词 → 返回候选 ChatView。

### 6.2 自由文本候选卡（view.kind = GOAL_TYPE_SUGGEST）

显示 1~3 个候选卡片上面带 confidence + reason，让用户点击确认。

### 6.3 EXAM_PROFILE 输入卡（view.kind = EXAM_PROFILE_INPUT）

动态字段表：按 goalType 从 exam_type_config.required_fields 渲染输入框。下方科目列表区，每条可改、可删、可加。

### 6.4 EXAM_PROFILE 确认卡（view.kind = EXAM_PROFILE_CONFIRM）

展示科目列表 + 来源标注 + 操作按钮：[确认科目并继续] / [修改] / [取消]。按钮文案禁用"生成"字样（生成入口唯一在 SUMMARY_CONFIRM，见 §3.5）。

卡片头部固定显示标注：**"以上科目未经官方核验，仅供确认参考，请以官方公告/招生目录为准"**——R1（手动输入）与 R2（搜索候选）都显示，R2 额外加 source_url 链接。

### 6.5 ASSESS 升级视图（view.kind = ASSESS_BY_SUBJECT）

按 goalType 条件展示：POSTGRAD / CIVIL / CERT 显示已确认的科目列表，每科分别选择 ZERO/BASIC/INTERMEDIATE/ADVANCED/不确定；可选填写薄弱项与已通过考试。OTHER 显示总体基础四档及“不确定/跳过”，不询问不存在或未确认的科目。

考试类按科目选择区底部固定显示说明（与 §3.6 契约一致）：**"我们会记录各科基础情况；当前版本生成计划暂不使用按科目详情。"** OTHER 也需明确总体基础在 LLM 生成路径的消费口径及 RULE 不按基础个性化。若用户跳过总体自评，摘要显示系统默认从基础内容安排，不把 ZERO 描述为用户自评。

### 6.6 chatText.js normalizeView

新 kind：`GOAL_TYPE_CHOICE` / `GOAL_TYPE_SUGGEST` / `EXAM_PROFILE_INPUT` / `EXAM_PROFILE_CONFIRM` / `ASSESS_BY_SUBJECT` 加 fallback 到 QUESTION。

### 6.7 mock 开关

沿用 `VITE_PLAN_CHAT_MOCK`，true 时前端自造 mock view。

---

## 7. 兼容与回退

### 7.1 旧会话迁移

- 旧 `goalType=EXAM`/`SKILL` 的会话：**不跑数据迁移、不在读取时改写值**。ChatSlotCodec.decode 保留 EXAM/SKILL 旧值原样读入（仅不再新写入）；旧会话重新进入 GOAL_TYPE 阶段时提示"可选择更精确的分类（考研/考公/资格证书）"，用户不重选也能走完全链——`GoalType.toPlanGoalType()` 对旧值兜底直通（EXAM→EXAM、SKILL→SKILL），旧会话的 plan.goalType 与生成行为完全不变（见 §3.4，v2 的"EXAM 沉降 OTHER"已废弃，那会让旧会话 plan.goalType 从 EXAM 翻成 SKILL）。
- 旧会话无 exam_profile_json 字段：DDL alter 表加字段允许 null，旧会话进 SUBJECT_CONFIRM 后行为不变；§3.5 一致性校验对无 exam_profile_json 的会话不生效。
- 旧 baseLevel 单值字符串：按 `{schema:1, overall:旧值, bySubject:{}, weakness:null, passedExams:[]}` 兼容读取；ASSESS 展示原总体档，考试类会话可选补充科目基础，不强制重填；用户提交新资料后再写 JSON 结构。

### 7.2 失败回退

| 场景 | 回退动作 |
|------|----------|
| 自由文本 LLM 未命中且未给候选 | 强制展示四卡片让用户选择 |
| EXAM_PROFILE 字段不齐 | 重复追问，最多 3 轮；超限提示"请改用其他类目" |
| 考研手动输入科目为空 | 让用户重填，不进入 SUBJECT_CONFIRM |
| exam_profile_json 与 subjects 投影不一致（生成前校验拦截） | 提示"科目资料已变更，请重新确认"，回退 SUBJECT_CONFIRM，不进入 GENERATING（见 §3.5） |
| goalType 为 null/未知值（映射失败） | 400 提示重新选择目标类型，会话停留 SUMMARY_CONFIRM，不猜测默认值（见 §3.4） |
| ASSESS 用户跳过 | baseLevel.overall=null，写日志；创建计划时显式写入系统默认 `ZERO`（不依赖列默认 BASIC）；SUMMARY 标注"未提供基础水平，系统将从基础内容开始安排"。LLM 按 ZERO 起步，RULE 不消费该值（§3.6） |
| R2 联网失败 | 展示手动输入按钮，不卡死 |
| LLM 总墙钟超时 | 沿用现 PlanGenerationTimeoutJob + RulePlanGenerator 兜底 |

### 7.3 不破坏契约

- 现有 handler 签名零侵入，仅扩展 GoalTypeHandler、GoalDetailHandler、AssessHandler 三处。
- 现有 ChatView 字段不变，仅新增 kind。
- 现有 195 单测应继续通过（其它分支不变）。
- 不动 ChatSlotCodec 现有 slot 名，仅改 GOAL_TYPE 枚举值集（新四类写入 + 旧 EXAM/SKILL 读取兼容）+ 扩展 BASE_LEVEL schema。
- **study_plan.goal_type 契约不变**：仍只落 EXAM/SKILL（§3.4 唯一转换点保证），存量数据与下游生成器零感知。

---

## 8. R1 范围严格声明

**R1 包含**：
1. GoalTypeHandler 扩展为四类关键词规则 + 否定/并列升级 + 自由文本 fallback；**关键词命中走识别确认卡，不直接落库**（§3.2）。
2. 新增 CHAT_GOAL_TYPE_SUGGEST 提示词与 GoalTypeSuggestService。
3. ChatSlotCodec GOAL_TYPE 允许值升级为新四类枚举（写入），decode 保留旧 EXAM/SKILL 读取兼容；`putGoalType` 删除"非 SKILL 即 EXAM"静默归一。
4. GoalDetailHandler 按目标类型分流：OTHER 走旧路径、其他三类进 EXAM_PROFILE。
5. 新增 ChatStage.EXAM_PROFILE + ExamProfileHandler + ExamProfileService。
6. 新增 exam_type_config 表 + 种子数据（subject_suggestion 定性为演示用通用提示，见 §4.1）。
7. plan_chat_session 加 exam_profile_json 字段。
8. `GoalType.toPlanGoalType()` 落地 + `PlanChatGenerateService.createPlan` 改走显式映射（§3.4）；`ChatConfirmOps.setGoalType` 白名单同步升级。
9. `ChatSlotCodec.validateRequiredSlots` 扩展 exam_profile_json ↔ subjects 投影一致性校验（§3.5）。
10. ASSESS 按目标类型条件式收集：POSTGRAD/CIVIL/CERT 对已确认科目逐科收集基础档，可选收集 weakness/passedExams；OTHER 保留总体基础四档。支持“不确定/跳过”，用户未提供 overall 时会话中保留 null，createPlan 显式写 `plan.base_level=ZERO`；EXAM_PLAN 模板补充/确认 ZERO 的“从基础内容开始”语义。R1 收集的 bySubject 等不进入生成上下文（§3.6）。
11. 新增 CHAT_GOAL_DETAIL_V2、CHAT_EXAM_PROFILE_ASK、CHAT_ASSESS_PARSED 提示词；CHAT_ASSESS_PARSED 仅用于用户自然语言描述基础的解析，卡片结构化提交优先，不调用 LLM。
12. 前端 **5 个**新卡片（GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST / EXAM_PROFILE_INPUT / EXAM_PROFILE_CONFIRM / ASSESS_BY_SUBJECT）+ chatSessionCore.js / chatText.js 适配 + 新 opKind（EXAM_PROFILE_CONFIRM 卡片固定显示“未经官方核验”标注，按钮文案不含“生成”）。
13. 新增单测 ≥ 18 用例：GoalTypeHandler（含否定/并列/纯肯定三组）+ GoalTypeSuggestService + GoalType 映射函数 + ExamProfileHandler + ExamProfileService + 投影一致性校验 + baseLevel JSON/旧单值兼容、overall→计划投影、null→系统默认 ZERO + 按目标类型条件式 ASSESS + 自然语言解析/结构化输入优先 + 会话/SUMMARY 保留 bySubject 且不进入生成上下文 + 旧会话端到端回归两类。

**R1 不包含**：
- exam_info 缓存表
- WebSearchGateway + Tavily 实现
- 联网搜索、招生目录整理、来源核验
- 跨会话科目资料复用

**R1 验收标准**：
- 新会话：点四类卡片 → 考研走 EXAM_PROFILE 手动输入科目 → 进 SUBJECT_CONFIRM → 走完旧链 → SUMMARY_CONFIRM 确认后才触发生成；落库 `study_plan.goal_type` 为 EXAM（非 POSTGRAD）。
- 投影一致性：人为构造 exam_profile_json 与 subjects 槽位不一致的会话，SUMMARY_CONFIRM 确认时被拦截并回退 SUBJECT_CONFIRM，不生成。
- goalType 未知值（直接 POST 含非枚举值）→ 400，不落库。
- 自由文本测试：未命中关键词 → LLM 给候选 → 用户确认 → 进 GOAL_DETAIL；关键词命中 → 识别确认卡 → 用户确认后才落库；否定句（"我不考研，想学吉他"）与并列句（"考研和吉他都想学"）均升级走 LLM 候选，不被规则直落。
- 旧会话（goalType=EXAM/SKILL）能继续走完原链，plan.goalType 与改造前一致；**端到端回归**（v2.2 新增，非仅枚举映射单测）：旧 EXAM 会话与旧 SKILL 会话各恢复一条 → 走完剩余阶段 → 生成成功 → 断言 plan.goalType / 生成模板与改造前同轨。
- 旧 baseLevel 单值会话**端到端回归**（v2.2 新增）：恢复 → ASSESS 复读（原值不变、不强制补填）→ 生成成功，plan.base_level 等于旧值。
- 新会话 OTHER 的 ASSESS 选择“不确定/跳过”：slots 中 overall 保持 null，创建计划显式写 `plan.base_level=ZERO`；SUMMARY 显示系统默认保守起步文案，不显示为用户自评。LLM 路径按 ZERO 起步；RULE 路径不读取 baseLevel，验收与演示文案不得声称它按用户基础做了个性化。
- POSTGRAD/CIVIL/CERT 的 ASSESS 依据已确认科目逐科展示选项，逐科回答及可选 weakness/passedExams 持久保存在会话并展示于 SUMMARY；OTHER 不显示科目问项。旧单值会话可恢复并展示原 overall，可选补充按科目资料，不强制重填。
- R1 验收明确区分“已收集”和“已用于生成”：bySubject/weakness/passedExams 可在会话与 SUMMARY 读回，但不得出现在 PlanContext/LLM 提示词或被描述为影响生成；overall 按 §3.6 规则处理。
- 证书分支验收**以教资为完整样例**：类别识别 + 学段收集 + 学段→科目映射建议 + 手动确认全链路；**其余证书条目按"配置就绪、演示提示"验收**（种子在库、类别可识别、科目走手动输入），不计入完整支持范围（§4.1 深度分级）。
- mvn test 全绿（现有 195 + 新增至少 18 ≈ 213+；以实现时实际测试总数为准）。
- 不联网情况下，考研分支走用户手动输入科目兜底可完成。

---

## 9. 文件清单（R1 计划新增/修改）

### 新增 DDL & 种子
- `time-planner/src/main/resources/db/schema_exam_type_config.sql`
- `time-planner/src/main/resources/db/seed_exam_type_config.sql`
- `time-planner/src/main/resources/db/seed_prompt_chat_route_v2.sql`
- `time-planner/src/main/resources/db/migrate_plan_chat_session_add_exam_profile.sql`

### 新增 Java（创新盘新代码）

`com.timeplanner.plan.chat.enums.GoalType` 枚举类（POSTGRAD/CIVIL/CERT/OTHER + 旧值 EXAM/SKILL 兼容读取 + `toPlanGoalType()` 唯一转换函数 + `parse()` 未知值拒绝，见 §3.4）

DTO：
- `ExamProfile`（含 fields Map + subjects List + sourceSummary）
- `ExamSubject`（含 code/name/sourceUrl/sourceTitle/queriedAt/sourceStatus/accepted）

服务：
- `ExamTypeService`：读 exam_type_config、教资学段映射、字段定义查询。
- `ExamProfileService`：写入/读取 exam_profile_json、按目标类型路由字段收集。
- `GoalTypeSuggestService`：自由文本 fallback 时的 LLM 调用。

Handler：
- `ExamProfileHandler implements StageHandler`

### 修改 Java

- `ChatStage` 加 `EXAM_PROFILE` 枚举值。
- `PlanChatStateMachine` 改 FORWARD 行。
- `GoalTypeHandler` 替换 RULES、改写分支逻辑、兼容旧值。
- `GoalDetailHandler` 加 goalType 分流（OTHER 走旧路径、其他三类进 EXAM_PROFILE）。
- `AssessHandler` 按 goalType 构造总体或按科目 ASSESS；支持跳过/不确定，并保留旧会话单值兼容。
- `ChatSlotCodec` GOAL_TYPE 允许值集更新（新四类写入 + 旧值读取兼容，`putGoalType` 删除静默归一）；BASE_LEVEL 支持 schema=1 JSON 写入和旧单值读取；`validateRequiredSlots` 扩展 exam_profile_json ↔ subjects 投影一致性校验（§3.5）。
- `ChatConfirmOps` 加 SET_GOAL_TYPE（白名单升级为新四类）、SET_EXAM_FIELD、ACCEPT_EXAM_SUBJECTS（含投影写入）、EDIT_EXAM_SUBJECTS、REJECT_EXAM_SUBJECTS、SUBMIT_ASSESSMENT（结构化逐科基础提交与服务端校验）。
- `PlanChatGenerateService` createPlan 的 goalType 落库改走 `GoalType.parse(...).toPlanGoalType()` 显式映射（§3.4，一处改动）。
- `ChatViews` 加 GOAL_TYPE_CHOICE、GOAL_TYPE_SUGGEST、EXAM_PROFILE_INPUT、EXAM_PROFILE_CONFIRM、ASSESS_BY_SUBJECT。
- `StageTexts` 加新文案常量（含"未经官方核验"固定标注文案）。

### 新增前端

- `time-planner-web/src/views/plan/chat/GoalTypeChoiceCard.vue`
- `time-planner-web/src/views/plan/chat/GoalTypeSuggestCard.vue`
- `time-planner-web/src/views/plan/chat/ExamProfileInputCard.vue`
- `time-planner-web/src/views/plan/chat/ExamProfileConfirmCard.vue`
- `time-planner-web/src/views/plan/chat/AssessBySubjectCard.vue`

### 修改前端

- `time-planner-web/src/api/planChat.js`（加 exam profile 确认 API、goal type suggest API）
- `time-planner-web/src/views/plan/chat/chatSessionCore.js`（处理新 view.kind）
- `time-planner-web/src/views/plan/chat/chatText.js`（normalizeView 兜底）
- `time-planner-web/src/views/plan/chat/StageControl.vue`（路由新 opKind）

### 新增测试

- `GoalTypeHandlerTest`（纯肯定命中 / 否定句升级 / 并列句升级 / 未命中 fallback 四组）
- `GoalTypeSuggestServiceTest`
- `GoalTypeMappingTest`（toPlanGoalType 全枚举映射 + 旧值兜底 + 未知值 400）
- `ExamProfileHandlerTest`
- `ExamProfileServiceTest`
- `SlotProjectionConsistencyTest`（validateRequiredSlots 投影一致性：一致通过 / 不一致拦截 / 无 exam_profile_json 的旧会话不受影响）
- `BaseLevelProjectionTest`（§3.6：JSON 与旧单值解码 / overall→同值投影 / overall=null→系统默认 `ZERO` / bySubject 等留在会话且未进入生成上下文）
- `LegacySessionRegressionTest`（§8 端到端回归：旧 EXAM/SKILL 会话恢复→生成 plan.goalType 同轨；旧 baseLevel 单值会话恢复→ASSESS 复读→生成）
- `AssessHandlerTest`（按 goalType 构造总体或按科目问项；跳过/不确定；旧单值会话兼容）
- `ChatAssessParsedTest`（自然语言解析；卡片结构化输入优先；失败不覆盖已有槽位）

**改动边界**：全在 `com.timeplanner.plan.chat.*` 子包；接入点白名单（DDL/种子/路由/菜单）单独提交；不动认证/RBAC 已验证代码。

---

## 10. 已闭合的未决项

| # | 问题 | 已定结论 |
|---|------|----------|
| 1 | 联网搜索 API | Tavily 为 R2 首选；Bing API 退役不考；SerpApi 仅备选 |
| 2 | 年度失效 | 人工 review 触发下年度重查；不写自动失效任务；旧年度记录保留为历史 |
| 3 | 来源核验 vs 用户确认 | 拆两层：缓存表 source_status 跨用户复用（**VERIFIED 仅由核验规则产出，用户接纳不参与**，见 §4.3 语义约束）、会话内 exam_profile_json.subjects[].accepted 每会话独立 |
| 4 | 用户基础收集 | 不新增阶段；扩展 ASSESS 为按目标类型条件式提问；不让 LLM 从 weeklyHours 推断 |
| 5 | 基础水平未提供时的处理（v2.3 定） | overall=null 保留在会话；创建计划显式写系统默认 `ZERO`，按保守起步策略处理，不声称是用户自评；LLM 沿既有提示词读取，RULE 不消费 baseLevel。bySubject/weakness/passedExams **已收集、本期不参与生成**，UI 如实标注（§3.6） |
| 6 | VERIFIED 核验强度（v2.2 定） | 四条判定（官方来源+年份+证据完整+**逐科目 excerpt 字面定位**）；取不到正文一律保持 PENDING；evidence_excerpt 落库供审计（§4.3） |

---

## 11. R2/R3 路线（仅说明，不在本轮执行）

### R2：联网搜索接入

- 建 `exam_info` 表（schema 见 §4.3，source_status 语义约束含 v2.2 收紧的四条 VERIFIED 判定）。
- `WebSearchGateway` 接口 + TavilyWebSearchGateway 实现；**正文抓取**（source_url 页面内容获取）为独立网关能力（如 PageFetchGateway 或复用搜索 API 的 raw_content 字段，R2 设计时定），核验必须基于正文而非搜索摘要。
- `ExamInfoSearchService.searchAndOrganize()`：构造查询词 → 调搜索 → LLM 二次整理（要求输出与科目一一对应的 evidence_excerpt，excerpt 必须摘自正文原文）→ 落 **PENDING**。
- **状态流转（v2.1 修正、v2.2 收紧）**：PENDING → 核验流水线判定（官方来源 + year_match=1 + 证据完整 + **逐科目 excerpt 字面定位**，四条同时满足，见 §4.3 第 2 条）→ VERIFIED / REJECTED；取不到正文 → 保持 PENDING。**用户接纳只写会话内 accepted，不参与 source_status 流转**；如需让用户确认参与人工审核，走 §4.3 第 4 条的独立审核载体，R2 设计时单独评审。
- 单会话 3 次搜索上限 + llm_call_log 双留痕。
- 来源类型标注：OFFICIAL_CATALOG/OFFICIAL_NOTICE/THIRD_PARTY/UNKNOWN。
- 招生年度匹配：年份不符 → year_match=0，展示强制警告；可核验但不得标 VERIFIED。
- 来源缺页 / 只有搜索摘要 → 拒绝标 VERIFIED（保持 PENDING 或判 REJECTED）。

### R3：分支精细化

- 教资学段科目组合拆配置表 cert_subject_map。
- 考研英语一/二、数学一/二/三、专业课参考范围配置（不依赖联网部分）。
- 考公行测/申论模板配置。
- 每类 ≥ 3 条 E2E 用例。

---

## 12. 风险

| 风险 | 影响 | 缓解 |
|------|------|------|
| LLM 候选分类置信度卡阈值边界摆动 | 用户分类确认体验抖 | confidence < 0.6 强制二次确认；>= 0.6 仍要用户点选不直接落库 |
| ChatSlotCodec schema 版本兼容 | 旧会话打不开 | schema=1；新字段 exam_profile_json 与 baseLevel JSON 形式都向后兼容 |
| ASSESS 升级逼问打乱节奏 | 用户流失 | 全部可选；"跳过"路径明确 |
| 旧 EXAM/SKILL 类目在新四类下无精确对应 | 旧会话若被改值会导致 plan.goalType 翻转 | v2.1 改为旧值原样读入不迁移 + toPlanGoalType 兜底直通（§7.1），旧会话生成行为零变化 |
| 前端 5 个新卡片通信量 | 联调复杂 | R1 全部走 mock 优先，再切真链路 |
| 考研 R1 走手动输入存在被简化使用风险 | 计划基础不准 | UI 标"手动输入，未经核验，请以官方目录为准" |
| "按科目基础暂不参与生成"标注降低用户填写意愿 | bySubject 数据稀疏，R2 接入时样本不足 | 诚实优先；标注同时说明"将用于后续版本"，给用户填写动机 |
| 识别确认卡对纯肯定输入多一次点击 | 略增交互成本 | 与点卡片同级的单次点击；换掉否定/并列误判静默落库的返工成本，净收益为正 |
| 现有 GoalDetailHandler.inferSubjects 路径仍被 SOME 老测试依赖 | 回归 | 仅 OTHER 用旧路径，老测试改 goalType=OTHER 适配，无须删测试 |

---

## 13. 用户确认结果

截至 v2.4 的十项决策均已确认；本次 v2.5 按用户最新意见修订 ASSESS 范围，第 5、8 项以以下更新口径为准：

1. **范围声明**：R1 不建 exam_info 表、不联网、考研走手动输入兜底 — ✅ 同意。
2. **状态机最小改动**：仅新增 EXAM_PROFILE 一阶段、改两行 FORWARD，其他不动 — ✅ 同意。
3. **goalType 双字段契约**（§3.4）：对话层四类、`study_plan.goal_type` 维持 EXAM/SKILL、转换唯一收敛在 `GoalType.toPlanGoalType()`、旧值兜底直通不迁移 — ✅ 同意。
4. **生成入口与投影**（§3.5）：SUMMARY_CONFIRM 唯一生成入口；exam_profile_json 为权威源、subjects 槽位为投影；生成前在 validateRequiredSlots 做一致性校验，不一致回退 SUBJECT_CONFIRM — ✅ 同意。
5. **基础水平消费口径**（§3.6）：明确 overall 投影进 plan.base_level；overall=null 保留在会话、生成时使用系统默认 ZERO（保守起步，不等同用户自评）；LLM 路径消费，RULE 不消费且不宣称个性化。bySubject/weakness/passedExams 在 R1 收集并展示，但不参与生成 — ✅ 已确认；v2.5 保持。
6. **source_status 语义与核验强度**（§4.3）：VERIFIED 仅由核验规则产出且须四条判定（含逐科目 evidence_excerpt 字面定位）；用户接纳只写会话 accepted；取不到正文保持 PENDING — ✅ 同意原则，核验细则留到 R2。
7. **自由文本关键词命中后走识别确认卡**（§3.2，v2.2 新增）：不直接落库；否定/并列句升级走 LLM 候选 — ✅ 同意。
8. **ASSESS 升级路径**（v2.5 最新口径）：R1 按目标类型条件式提问；POSTGRAD/CIVIL/CERT 收集已确认科目的逐科基础，OTHER 收集总体基础；支持自然语言解析但用户结构化选择优先。按科目数据本期只存会话并展示，不宣称已参与计划生成 — ✅ 按用户最新意见修订。
9. **LLM 仅在用户未点卡片、关键词未命中（或否定/并列升级）时介入分类** — ✅ 同意。
10. **种子定性**：subject_suggestion 统一按"演示用通用提示"处理，教资做完整样例、其余证书以手动输入为主路径 — ✅ 同意。

**全部 10 项已确认。进入 R1 文件级改动清单（见独立文档），用户过目后再落地代码。**
