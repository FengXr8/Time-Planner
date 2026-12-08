# 模块 D「学习计划生成 Agent」设计方案 v2

> 版本 **v2.0** · 2026-12-06 · 状态：**定稿待实施**
> 本版覆盖 2026-10-31 v1 全部口径。v1 的方案 A（PlanAgentLoop 评估-修正循环）与方案 B1（对话壳）**已于 11-04 前全部落地并通过 120 用例基线**，其代码骨架章节已完成历史使命，本文不再保留。
> v2 的主题：**分类模型 + 采集维度深化 + 方案卡确认 + 计划确认前手动编辑**，以教师资格证为首个纵深场景。
> 定稿讨论记录：2026-12-06 会话（决策依据见 §9）。

---

## 1. 现状基线（v2 的起点）

已落地且 v2 **不改**的资产：

| 资产 | 状态 |
|---|---|
| 三层防线生成链路（L1 解析重试 / L2 六项校验 / L3 规则兜底） | 120 用例全绿，30 用例基线报告已跑 |
| 对话壳 B1（`plan.chat` 41 文件，固定 9 阶段状态机） | 真实 HTTP 冒烟跑通：9 阶段收集 → 生成（4 阶段 75 任务） |
| 贪心排程器（`plan.dispatch`，均摊装填三层 + 空日独占） | 模块 E 已验收，**v2 全程不碰** |
| 滚动重排（`plan.replan`） | 模块 E 已验收，**v2 全程不碰** |
| 提示词两套体系 | 生成侧 EXAM_PLAN/SKILL_PLAN/REPLAN（一次性使用）；收集侧 7 条 CHAT_*（按阶段零星触发的抽取/推断器，不回复用户） |

v2 只动**收集侧 + 生成提示词 + 确认流**；排程、重排、规则兜底、认证/RBAC 零改动。

---

## 2. v2 目标

1. 计划质量提升：采集维度从 7 个硬参数扩展为"参数 + 个性化策略维度"，计划粒度细化到**节级**（对教资这类大纲公开的考试）
2. 分类落地：目标分类四级结构 + 白名单边界，系统支持的范围内保证计划质量下限，范围外显式拒绝
3. 人机协同闭环：**AI 起草 → 用户确认方案 → 用户可手动编辑计划树 → 确认后按最终版排程**（AI 提议、人类定稿、算法执行）
4. 论文口径收口：创新点 = ①LLM 自适应追问与跳步（路线 A）②三层防线可靠性 ③LLM 意图层生成 + 贪心排程分工；不追求"LLM 全自主"

---

## 3. 目标分类模型（四级结构 + 白名单）

### 3.1 结构

```
一级：目标大类（决定模板与收集分支）
├─ EXAM 封闭认证型 → EXAM_PLAN 模板 + 考试配置收集流（有官方大纲/固定科目/硬截止）
└─ SKILL 开放成长型 → SKILL_PLAN 模板 + 自由收集流（熟练度积累/自我评价）

二级：目标类别（仅归组，不产生独立代码分支）
   EXAM：研究生考试 / 公职类 / 教师类 / 证书类
   SKILL：乐器艺术 / 职业技能

三级：具体目标（白名单的最小判定单位，判型提示词只认这一层的名字）
   EXAM：考研 / 考公 / 教资 / 四六级 …
   SKILL：吉他 / 钢琴 / 绘画 / 书法 / Python / Java …

四级：科目/条目
   EXAM：由 exam_type_config 种子数据承载（如教资：科目一/二/三）
   SKILL：无固定科目，训练条目由用户自定
```

### 3.2 判定与拒绝规则

- **EXAM 严格白名单**：数据边界 = 支持边界。配置表没有的考试强行生成只会产出幻觉计划，因此白名单外目标判为 `UNSUPPORTED`
- **SKILL 三级只做推荐项**：下拉提供常见技能快捷选择，输入框允许自由填写（技能类无官方大纲，生成走通用训练原则，开放输入无额外成本）
- **UNSUPPORTED 优雅拒绝（2026-12-06 实现口径调整）**：拦截走**确定性 config 查找**——判型识别的三级目标在 `exam_type_config` 无对应行 → 直接说 UNSUPPORTED 且不推进阶段；RULE 离线模式同样生效。`CHAT_GOAL_TYPE` v2 提示词行（含 unsupported 输出类）**入库但不激活**，待后续需要 LLM 模糊判型增强时再激活并同步改 `GoalTypeSuggestService.parse` 的输出契约。回复话术礼貌拒绝 + 展示支持列表（可点选项引导就近改选），**不硬报错、不生成计划**
- **混合型目标（封闭+开放共存）不做**：差异通过"条目级类型标签"的思路留作展望（§9.4），v2 代码里不出现第三条流水线

### 3.3 设计原则（论文口径）

- 一级分类对应**计划形态的实质差异**（大纲倒排 vs 熟练度进阶）；二级及以下的差异是**数据问题而非结构问题**，用配置表达而非代码分支
- "系统支持的目标范围由领域知识库覆盖度决定，知识库未覆盖的类型显式拒绝而非降级生成，保证计划质量下限"——写进设计原则

---

## 4. 采集设计（路线 A：固定阶段 + 自适应追问）

### 4.1 路线定稿

**保留固定 9 阶段骨架 + LLM 自适应追问/跳步**；整层自适应重写（无固定阶段、LLM 全权决定问什么）已评估并放弃，写进展望（§9.4）。

理由：
1. 个性化是**内容驱动而非流程驱动**——计划 = f(采集到的槽位值)，两个用户走同一流程但槽位值不同，计划天差地别
2. 固定骨架给三样东西：可兜底（LLM 失败退回选项填写）、可测试（120 基线靠流程可预测）、成本可控（阶段封顶 = 调用次数封顶）

自适应体现在阶段**内部**：
- 每阶段 LLM 动态追问 **0~2 次**（问不出就降级到选项兜底，沿用 SUBJECTS_DEGRADED 范式）
- 用户一句话含多个信息时**并行确认 2~3 项**（回显识别值逐项点改，沿用 meta.display 机制）

### 4.2 维度清单（定稿）

| 归属 | 维度 | 数据类型 | 来源 | 说明 |
|---|---|---|---|---|
| 通用 | 每周投入时长 | 数值（0.5~70h/周） | 用户 + LLM 抽取 | 现有 HABIT |
| 通用 | 目标日期 | 日期 | 用户 + ChatDateParser | 现有 DEADLINE |
| 通用 | 基础水平 | 枚举四档 | 选项 | 现有 ASSESS |
| 通用 | 教材目录/大纲 | 长文本（≤5000字，可跳过） | 粘贴 | 现有 MATERIAL，v2 强引导（检测到已配置大纲的考试时提示默认可用） |
| EXAM 专属 | **学段与科目** | 选项（来自四级配置） | exam_type_config | 教资：幼/小/中 学段 → 科目集合 |
| EXAM 专属 | **备考段** | 枚举（笔试 / 面试 / 全流程） | 选项 | v2 仅支持笔试，选面试 → 礼貌提示暂不支持（§9.4 展望） |
| EXAM 专属 | **已过科目** | 多选 + 有效期 | 选项 | 有已过科目则只排未过科；有效期临期可提示 |
| EXAM 专属 | **目标强度** | 枚举 + 科目勾选 | 选项 | 全过 / 分科求稳 / 保底过 N 科；规则 = 勾选科目 priority 上调、未勾降为可选（**规则由用户自选科目，系统不替用户决定保哪科**） |
| EXAM 专属 | **诊断自评** | 网格控件（一轮完成） | 控件 | 按四级科目模块逐个自评（没学过/学过忘了/较熟）+ 错题类型多选；**不占对话轮数，做成一个多选/网格控件** |
| SKILL 专属 | 训练条目 | 自由文本 | 用户 | 无官方数据 |
| SKILL 专属 | 练习频率偏好 | 枚举 | 选项 | 每日 / 隔日 / 周末集中（v2 落地：ASSESS 阶段内一问，不新增阶段；口语「每天/隔天/周末/随便」走兜底匹配） |
| ~~砍掉~~ | ~~时段偏好~~ | — | — | **已评估砍掉**：排程按日总量装箱、一天内任务顺序不由排程器决定，该维度只有提示词软收益；轮数预算紧张（依据见 §9.3） |

> **专属维度通用性规则**：EXAM 专属维度只是"骨架级槽位"，**其出现与否与取值范围由三级考试的 exam_type_config 声明**，Stage Handler 按配置动态渲染问句——配置里没有的维度直接跳过（如考研不问学段、四六级不问备考段），有就问。**代码中不得硬编码任何考试的维度取值**；每个考试可声明自己的维度集与选项（如考研的"学段"替换为"院校专业+学硕/专硕"，考公的"备考段"=笔试/面试）。后续新增考试与教资取值冲突时，一律走配置声明解决，不改流程骨架。

### 4.3 轮数与文案纪律

| 限制项 | 值 |
|---|---|
| 总对话轮数上限 | 15 轮（超限锁定改选项，沿用现 LOCKED 机制）；**该值为教资场景预算，非全局固定**——各场景在 exam_type_config 声明自己的轮数预算，新场景加入时按其维度集重新核算（见 §8） |
| 单阶段追问 | ≤2 次 |
| 一次确认信息项 | ≤3 项 |
| 教资场景总轮数预算 | ≈14 轮（9 阶段 + EXAM_PROFILE 4 个选择题 + 诊断 1 轮） |

内容侧铁律：
1. **一次只问一件事**；复合提问拆开
2. **能选择题不问开放题**——每个开放题 = 一次 LLM 抽取调用（可能失败、要兜底）
3. **开放题必须配降级话术**（抽取失败退化为手动填写）
4. 先客观后主观；可跳过项明确给"跳过"出口
5. 选项 ≤4 个 + "其他"出口；文案具体到可自我判断（"零基础：没系统学过"好于"入门"）；回显用户已选值

**话术红线（延续现状）**：用户可见回复 100% 出自 StageTexts 固定话术池，LLM 不产出任何一句回复——这是确定性测试的基础，v2 所有新阶段必须延续。

---

## 5. 首个纵深场景：教师资格证

### 5.1 采集流（在现有骨架上扩展）

```
GOAL_TYPE 识别"教资"（白名单内）
→ EXAM_PROFILE（4 问全选项）：学段 → 备考段（v1 仅笔试）→ 已过科目 → 目标强度
→ SUBJECT_CONFIRM：按学段+备考段自动出科目初稿（来自配置），用户增删改
→ DEADLINE：考试日期
→ HABIT：每周投入
→ 诊断 DIAGNOSIS（**条件路由**：仅当 exam_type_config 声明了诊断模块清单时进入，否则由 ASSESS 直跳 MATERIAL——保证现有流程零回归）
→ MATERIAL：默认用配置中的官方大纲节级目录，可粘贴替换
→ SUMMARY + 方案卡确认 → 生成
```

> **第一波已落地骨架**：`ChatStage.DIAGNOSIS`、`PlanChatStateMachine` 条件流转、`DiagnosisHandler` 均已接入；`exam_type_config` 无 `diagnosis_modules` 声明时由 ASSESS 直跳 MATERIAL（`ChatConfirmOps.nextAfterAssess`），等价原流程、零回归。教资种子数据与诊断网格渲染内容留第二波。

### 5.2 数据规格（exam_type_config 教资种子）

| 配置项 | 内容 |
|---|---|
| 三级目标 | 教资（教师类） |
| 学段维度 | 幼儿园 / 小学 / 初中 / 高中（四档；初中、高中各自含科目三且目录独立——初高中是两场独立考试，科目三大纲/课标不同） |
| 备考段 | 笔试（v2 支持）；面试/全流程 → 暂不支持提示 |
| 科目结构 | 科目一 综合素质 / 科目二 教育知识与能力 / 科目三 学科知识（**只提供框架，节级目录靠用户 MATERIAL 粘贴**）；幼/小学段无科目三，初/高中段科目三按学段独立挂载 |
| 节级目录 | 科目一约 5 模块、科目二约 8 模块，到章节级（官方大纲模块），含分值权重 |
| 诊断模块清单 | 与节级目录同源，供诊断自评网格使用 |

> 科目一/科目二做全节级种子；科目三学科种类太多，只给框架。维度池里"普通话/认定地"等只影响时间轴旁注的信息，v2 不采。
>
> **第二波落地状态（2026-12-06）**：以上配置已全部落库。`db/seed_exam_teacher.sql` 写入 4 个维度（学段/备考段/已过科目/目标强度，含选项；已过科目选项按学段收敛，幼/小无科目三）、13 个诊断模块（科目一 5 + 科目二 8）、科目一/科目二节级目录与分值权重、科目三 `placeholder` 框架；`db/schema_exam_syllabus.sql` 新增 `syllabus` JSON 与 `dialogue_budget`（15，仅声明，运行时上限仍走全局 `max-msg-count`）。跳过 MATERIAL 时以该大纲渲染默认材料（实测 494 字）。

### 5.3 面试段边界

选"面试"或"全流程"时：礼貌提示"面试备考规划即将上线，当前支持笔试"，引导回笔试选项。面试计划形态（试讲练习/结构化题库）完全不同，**不做半吊子支持**。

> 已落地：`StageTexts.EXAM_SCOPE_UNSUPPORTED`；`ChatConfirmOps.setExamDimensions` 清空该值、重问当前维度，阶段不推进（`ExamDimensionFlow.scopeSupported` 判定）。

---

## 6. 生成与确认流

### 6.1 EXAM_PLAN v2（模板入库新版本，is_active 切换可回滚）

占位符在现有 10 个基础上新增（维度值自 `study_plan.exam_dimensions` JSON 单列读取——扁平 Map，键名固定五个、值扁平字符串禁嵌套；确认为计划态快照，从对话 slots 拷贝冻结，不与 plan_chat_session.slots 共用）：

```
{stage}       学段（幼/小/中）
{examScope}   备考段（v2 固定笔试）
{passedSubjects}  已过科目（逗号分隔，可为空 → 全科生成）
{intensity}   目标强度 + 保底科目勾选结果
{moduleDiagnosis} 分模块自评结果（模块名:状态 列表）
```

生成约束升级（领域约束条款追加）：
1. 任务粒度到**节级**：标题 = "科目·模块·章节：动作"（示例："科目一·职业理念：材料分析高频考点精讲+真题"）
2. 每任务标注**任务类型**（输入/做题/背诵/输出）——**字段承载（2026-12-06 定稿）**：`TaskSuggestion` 加 `taskType` 字段（枚举 `TaskType`：INPUT/PRACTICE/RECITE/OUTPUT，模板 JSON Schema 由 `BeanOutputConverter` 自动要求输出，反序列化对枚举名/中文标签/英文别名容错）→ `PlanTask` 加 `task_type` 列（**可空**：RULE 兜底生成与手工清单计划置 NULL，不参与 §6.2 校验）。标题前缀（如「【背诵】…」）仅作前端展示的可选装饰，**不作为数据载体**，校验器不解析标题。任务类型支撑薄弱模块的任务形态选择（自评"学过忘了"的模块偏做题与背诵，"较熟"的偏输出与真题）
3. 已过科目**不生成任务**；保底策略映射：勾选科目任务量上调、未勾科目降为 priority=3
4. 薄弱模块（自评差的）任务量倾斜且**前置**
5. 任务总数上限 60、单阶段 ≤20（沿用 P0 修复条款）

> **第一波状态**：`PlanContext` 已新增上述 5 个字段，`from(StudyPlan)` 传空串、`toMap()` 输出空串占位（本波渲染为空，不影响现有生成）；`EXAM_PLAN` v2 模板行已入库 `is_active=0`、未激活，故当前生成行为不变。**激活模板并把槽位值真正喂给 LLM 属第二波**。
>
> **第二波状态（2026-12-06）**：`EXAM_PLAN` v2 已激活（`seed_prompt_exam_activate_v2.sql`，v1 保留可回滚）；5 个占位符接真值——`study_plan.exam_dimensions` JSON 单列 → `PlanContext.from()` → `toMap()`；实测 LLM 生成 52 任务（≤60），已过科目任务为 0。RULE 兜底（红线不改）不产出 `taskType`（NULL），故其二至四项约束不生效，属预期。

> **第三波状态（2026-12-06，SKILL 最小实现）**：SKILL 复用同一骨架，**不加考试专属分支**——`GoalDetailHandler` 仅 EXAM 走 `EXAM_PROFILE`，SKILL 直接进 `SUBJECT_CONFIRM`。练习频率作为 ASSESS 阶段内一问采集（`ChatSlotCodec` 槽位 `practiceFrequency` + `exam_dimensions` 同名单键），零流转改动。`SKILL_PLAN` v2 入库并激活（`seed_prompt_skill_v2.sql` + `seed_prompt_skill_activate.sql`，v1 保留可回滚）：新增占位符 `{practiceFrequency}`（`PlanContext` 第 7 字段），并按频率约束单任务时长（每日 20~45 / 隔日 30~60 / 周末集中 45~90，均 ≤90 分钟）。话术全部进 `StageTexts`（`PRACTICE_FREQUENCY_ASK` / `PRACTICE_FREQUENCY_OPTIONS` / `practiceFrequencyOk`）。

### 6.2 L2 校验增项（PlanRuleValidator）
在现有六项校验基础上追加（EXAM 场景）：
1. **科目覆盖率**：目标科目集合中每个科目都有任务（已过科目除外）——漏一科即不合格
2. **模块覆盖**：每科目至少 1 个模块有任务
3. **任务类型分布**：不允许全是"输入"类任务（无做题/输出则警告）
4. 目标强度映射检查：保底科目 priority 不高于未勾科目

> **第二波落地状态（2026-12-06）**：四项均实现于 `PlanRuleValidator.validateExamAdditions`，统一遵循「可解析才校验、否则跳过」——表单通道、旧计划、RULE 兜底计划不被误报。科目覆盖逐科列出缺失；模块覆盖从 `{moduleDiagnosis}`（`模块名:状态`）解析模块名并匹配任务标题；任务类型读结构化 `taskType`（不解析标题），已标注 ≥3 条且全为 INPUT 才告警；强度映射约定 `保底:科目A、科目B`，检查保底科目 priority=1、未勾科目不为 1。另据 §6.1 第 5 条补「单阶段 >20 条」告警。全部只记 warning，不阻断生成。
>
> 顺带修正：任务总数上限裁剪由「顺序截断」改为「按阶段占比均摊」——原实现会在长周期 RULE 计划上把 4 阶段压成 1 个阶段（60 条任务挤在一段），违反阶段数与单阶段上限。

### 6.3 计划确认前手动编辑（v2 新增能力，关键流程变更）

```
LLM 生成意图层计划（阶段+任务，无日期）
→ 【新】计划树编辑态：用户在确认前可自由增删改阶段与任务（标题/时长/优先级/任务类型）
→ 用户确认最终版
→ 按确认后的树交贪心排程器装填（排程器吃"阶段+任务清单"作为输入，
   LLM 起草还是用户改过对它完全透明）
```

- 后端：新增确认前的树更新接口（复用 PlanTreeService.replaceTree 的幂等模式）；状态机在 SUMMARY_CONFIRM 后增加 EDITING 分支（或不加新阶段、在现有确认页承载，实现时按前端交互形态定）
- 前端：计划树编辑 UI（现有"摘要单项修改"的扩展版：阶段卡片 + 任务行增删改）
- 论文口径：**AI 起草、人类定稿、算法执行**——三方分工在答辩里是完整闭环

> **第三波落地状态（2026-12-06）**：**不新增 EDITING 阶段**——确认页本身就是编辑态（零流转改动）。后端直接复用既有接口：`PUT /api/plans/{id}`（`updateTree`，DRAFT 限定全量替换）+ `POST /api/plans/{id}/confirm`（DRAFT→CONFIRMED 并按最终树交贪心排程，重复确认幂等 `isNew=false`），**排程器输入与实现零改动**。前端 `PlanPreviewStep.vue` 已是完整行内编辑（阶段折叠 + 任务表格增删改 + 计划参数就地改 + 保存/下发），本波只补「任务类型」列并把 `taskType` 随树保存。
>
> **同波修复真 bug**：`PlanTreeUpdateRequest.TaskItem` 缺 `taskType` 字段、`updateTree` 重建 `TaskSuggestion` 用 5 参构造器 → 用户改任一任务即导致整棵树 `task_type` 被清空。已补字段 + 改 6 参 `TaskType.from(...)` 重建，并回读 `PlanDetailVO.TaskVO.taskType` 供编辑态回显。
>
> 下发确认弹窗文案：**「确认后开始排程，任务内容仍可在待办页调整」**（不写"结构将不可再改"——排程后任务仍可在待办页打卡/调整，避免用户误解为完全锁死）。

### 6.4 排程层（不动）

贪心排程器（均摊装填：留复习预算 → 满容量 → 空日独占）照旧。日容量 = 用户申报周投入折算 + 10% 预算缓冲 + 单日硬顶。**时段偏好已砍，排程不感知时段。**

---

## 7. 实施顺序与文件级清单

### 7.1 顺序（波次推进，每波保测试基线全绿）

```
第一波：EXAM 骨架改造（所有考试型目标受益）
第二波：教资纵深（配置数据 + 话术 + 全流程跑通）
第三波：SKILL 最小实现（复用骨架，砍掉考试配置分支）
第四波：其他考试铺数据（考研/考公/四六级 = 加配置行）
```

> 第二波完成后**先补第三波再铺第四波**：论文里两级分类是核心设计，只有 EXAM 一条腿时分类模型等于没验证。
>
> **第三波已完成（2026-12-06）**：SKILL 最小实现（练习频率 + `SKILL_PLAN` v2）+ 确认前手动编辑（复用 `PUT /plans/{id}`，含 taskType 清空 bug 修复）+ 前端方案卡/诊断网格/计划树编辑态。`mvn test` 274 用例全绿。
>
> **第四波已完成（2026-12-07）**：保底强度修复（`EXAM_PLAN` v3 + L2 确定性占比检查）+ 四六级场景（`CET_4`/`CET_6` 配置行 + 通用维度容器 `_dims`，`history` 维度零硬编码接入）+ `SCORE_TARGET_RISKY` 告警。`mvn test` 294 用例全绿；34 用例 v2 基线 100% 成功。
>
> **第五波已完成（2026-12-08）**：考研场景（`POSTGRAD_DEFAULT` 配置行，五维度：目标强度/数学卷种/英语卷种/专业课类型/备考轮次）+ `EXAM_PLAN` v4 通用维度注入 `{extraDimensions}`（顺带打通 CET `history` 的落库不注入缺口）。`mvn test` 300 用例全绿；37 用例基线 100% 成功。考公（CIVIL）留待下一波。
>
> **第六波（冻结前小修）已完成（2026-12-08）**：诊断网格跟科目走（动态科目场景不再问错模块）+ `EXAM_PLAN` v5 自拟模拟卷禁令 + 四行裸配置下架。`mvn test` 305 用例全绿；功能面冻结，可打 tag。

### 7.2 第一/二波预测文件清单（Trae 按本节执行）

| 类别 | 文件 | 改动 |
|---|---|---|
| 纯新增 | `db/schema_exam_seed.sql` | 教资种子数据（学段/备考段/科目结构/节级目录/分值权重/诊断模块清单） |
| 接入点修改 | `chat/stage/ChatStage.java` | 新增 DIAGNOSIS 阶段 |
| 接入点修改 | `chat/stage/StageTexts.java` | 新维度话术（学段/备考段/已过科目/目标强度/诊断/UNSUPPORTED） |
| 接入点修改 | `chat/ChatSlotCodec.java` | 新槽位（stage/examScope/passedSubjects/intensity/moduleDiagnosis） |
| 接入点修改 | `chat/service/ExamProfileService.java`、`ExamTypeService.java` | 学段+备考段支持 |
| 接入点修改 | `chat/llm/` + prompt_template 表 | CHAT_GOAL_TYPE 加 UNSUPPORTED 输出类；新增 v2 版本行 |
| 接入点修改 | `dto/PlanContext.java` | 新字段 + toMap() 新占位符 |
| 接入点修改 | `service/PlanRuleValidator.java` | §6.2 增项 |
| 接入点修改 | `service/PlanTreeService.java`（或新增确认前编辑接口） | §6.3 手动编辑 |
| 前端 | AI 制定计划页 | 方案卡 + 计划树编辑态 + 诊断网格控件 |
| 测试 | 对话层新增单测 | 新维度/UNSUPPORTED/编辑流/校验增项，基线只增不减 |
| **不改** | `plan/dispatch/`、`plan/replan/`、`RulePlanGenerator`、认证/RBAC、基础 6 表 | 红线（§9.1） |

提交纪律：**纯新增与接入点修改分开提交**（既有规矩）。

#### 第一波落地状态（2026-12-06，EXAM 骨架改造，247 用例全绿）

**已落地（纯新增）**
- `db/schema_exam_dimensions.sql`：幂等给 `exam_type_config` 加 `dimensions` JSON 与 `diagnosis_modules` JSON 两列（仅 schema、无种子数据；information_schema 预检 + 存储过程，重复执行安全）
- `db/seed_prompt_exam_v2.sql`：两条 `prompt_template` 新行，**均 `is_active=0`**——`CHAT_GOAL_TYPE_SUGGEST` v2（加 UNSUPPORTED 输出类 + 白名单 + SKILL 开放输入）、`EXAM_PLAN` v2（5 新占位符 + §6.1 生成约束）；v1 行保持激活，**线上行为零变化**
- `chat/stage/handler/DiagnosisHandler.java`：新 `@Component`；config 无诊断模块 → 静默推进 MATERIAL（不渲染、不占轮），有则渲染诊断网格

**已落地（接入点修改）**
- `ChatStage` 加 `DIAGNOSIS`（ASSESS 与 MATERIAL 之间）；`PlanChatStateMachine` 登记 `ASSESS→{DIAGNOSIS,MATERIAL}`、`DIAGNOSIS→{MATERIAL}`；`ChatViews` 补穷尽 case
- `ChatSlotCodec` 加 5 槽位（键/白名单/解析/读写器/`FIELD_NAMES`），`SCHEMA_VERSION` 不变
- `StageTexts` 加 v2 维度话术 + `unsupported(支持列表)` 拒绝话术（话术只在本类，不硬编码选项取值）
- `ExamTypeService`：`ExamTypeConfig` 加 `dimensions`/`diagnosisModules`；新增 `parseDimensions`/`supportedExamList`/`resolveConfig`；**修复 `resolveExamCode` 白名单**——CERT 分支仅命中「教资/教师资格/教师证」才返回，CPA/CFA 等返回 null → config 缺失 → 走 UNSUPPORTED；`ExamTypeConfigMapper` SELECT 补两列
- `ExamProfileHandler`：config==null 改走 `StageTexts.unsupported(...)`，不推进、不建计划
- `ChatConfirmOps`：apply 加 `SET_EXAM_DIMENSIONS`/`SET_DIAGNOSIS`；ASSESS 后阶段按 config 条件路由（`nextAfterAssess`）
- `PlanContext` record 末尾加 5 个 String 字段；`from(StudyPlan)` 传空串、`toMap()` 输出空串占位

**已落地（测试）**
- 新增 `ExamV2SkeletonTest`（13 用例：白名单判型 / UNSUPPORTED 拦截 / 5 槽位读写 / 诊断 config 空静默跳过 / toMap 占位 / 状态机 DIAGNOSIS 路由），全绿

**本波明确不做（留后续波次，红线内不碰）**
- 教资种子数据（`db/schema_exam_seed.sql` 的学段/科目/节级目录/诊断模块清单）→ 第二波
- `PlanRuleValidator` §6.2 增项、`PlanTreeService` §6.3 确认前编辑 → 后续波次
- SKILL 流水线、前端（方案卡 / 计划树编辑态 / 诊断网格控件）→ 后续波次
- `EXAM_PLAN` v2 模板激活并接入生成 → 第二波（当前 `is_active=0`，生成行为不变）
- `plan/dispatch/`、`plan/replan/`、`RulePlanGenerator`、认证/RBAC → 全程零改动（红线 §9.1）

> 验收：`mvn test` 247 用例 0 失败 0 错误（较基线 +13，零回归）。RULE 离线模式现有 9 阶段不回归；无教资配置时新维度/诊断静默跳过；白名单外输入（如「考 CPA」）走 UNSUPPORTED 话术不建计划。

#### 第二波落地状态（2026-12-06，教资纵深，264 用例全绿）

**已落地（纯新增）**
- `db/schema_exam_syllabus.sql`：`exam_type_config` 加 `syllabus` JSON（科目→模块→章节+权重，`placeholder=true` 表示仅框架）与 `dialogue_budget` INT
- `db/schema_study_plan_exam_dimensions.sql`：`study_plan` 加 `exam_dimensions` JSON 单列（**加列 vs JSON 的取舍**：维度由配置声明，选单 JSON 列使新增考试维度无需改表，与 §4.2/§8 一致）
- `db/seed_exam_teacher.sql`：四学段 / 备考段 / 已过科目 / 目标强度声明 + 13 诊断模块 + 科目一 5 模块、科目二 8 模块的节级目录与分值权重 + 科目三框架 + `dialogue_budget=15`（幂等：INSERT IGNORE + UPDATE）
- `db/seed_prompt_exam_activate_v2.sql`：`EXAM_PLAN` 旧版失活、v2 激活（幂等，附回滚语句）
- `chat/service/ExamDimensionFlow.java`：按配置顺序逐问的共享流程（`next/write/askText/viewPending/scopeSupported`），被 `ExamProfileHandler` 与 `ChatConfirmOps` 共用，保证两条入口问句一致
- 新单测：`ExamTeacherScenarioTest`（12 用例）、`PlanRuleValidatorV2Test`（5 用例）

**已落地（接入点修改）**
- `StudyPlan` 加 `examDimensions`（JacksonTypeHandler）；`PlanContext.from()` 从该列取 5 键真值；`PlanChatGenerateService.createPlan` 写维度、**落库科目剔除已过科目**、`exam_dimensions` 为空时保持 null（等价表单通道）
- `ExamTypeService`：`ExamTypeConfig` 加 `syllabus`/`dialogueBudget` + `defaultSyllabusText()`（节级大纲渲染）；`ExamTypeConfigMapper` SELECT 补两列
- `ExamProfileHandler`：维度逐问（配置为空完全走原流程）；`ChatConfirmOps`：`SET_EXAM_DIMENSIONS` 改单维度写入 + 面试拒绝 + 提交后推进；`ChatViews` 增 `mode=DIMENSION`；`StageTexts` 增 `EXAM_SCOPE_UNSUPPORTED`/`MATERIAL_DEFAULT_HINT`/`MATERIAL_DEFAULT_USED`
- `MaterialHandler`：配置有节级大纲时提示可直接跳过；`ChatConfirmOps.setMaterial(skip)` 写入默认大纲
- `PlanRuleValidator`：§6.2 四项 + 单阶段 ≤20 告警 + 任务上限裁剪改「按阶段占比均摊」
- `ExamV2SkeletonTest`：`ExamTypeConfig` 构造补 2 参数

**端到端冒烟（本地库 + 真实应用）**
- LLM 模式：11 阶段全流程 → `GENERATING` → `DRAFT`；`generator=LLM`、52 任务（≤60）、已过科目 0 任务
- RULE 模式（命令行强制 `--timeplanner.plan.generator=rule`，环境变量默认值为 llm）：同样全流程 → `DRAFT`；`generator=RULE`、**4 阶段 × 15 任务**
- 两次均验证：`study_plan.exam_dimensions` 五键真实落库、`subjects` 已剔除已过科目、`reference_material` 为 494 字默认大纲

**本波明确不做**
- `PlanTreeService` §6.3 确认前手动编辑、前端（方案卡 / 计划树编辑态 / 诊断网格控件）→ 后续波次
- 面试/全流程备考计划形态（话术拒绝已就位）→ 后续版本
- `dialogue_budget=15` 仅声明入库，未接运行时上限
- `plan/dispatch/`、`plan/replan/`、`RulePlanGenerator`、认证/RBAC → 全程零改动（红线 §9.1）

> 验收：`mvn test` 264 用例 0 失败 0 错误（较第一波 247 +17，零回归）。

#### 第三波落地状态（2026-12-06，SKILL 最小实现 + 确认前手动编辑，274 用例全绿）

**已落地（纯新增）**
- `db/seed_prompt_skill_v2.sql`：`SKILL_PLAN` v2 行（`{practiceFrequency}` 占位符 + 按频率切分时长约束），`is_active=0`
- `db/seed_prompt_skill_activate.sql`：同 code 全置 0 → v2 置 1，附回滚语句
- `chat/SkillFlowTest.java`（6 用例）、`chat/DiagnosisViewTest.java`（3 用例）

**已落地（接入点修改）**
- `dto/PlanTreeUpdateRequest`：`TaskItem` 加 `taskType`（`@Size(max=16)`）；`service/StudyPlanService.updateTree` 改用 6 参 `TaskType.from(...)` 重建 `TaskSuggestion`，`PlanDetailVO.TaskVO` 回读 `taskType`（**修复整树 taskType 清空 bug**）
- `chat/ChatSlotCodec`：加 `practiceFrequency` 槽位（键/白名单/解析/读写器/`FIELD_NAMES`/`examDimensions` 末位）
- `chat/ChatViews`：ASSESS 分支按场景分流（SKILL → `CHOICE_LIST` + `mode=PRACTICE_FREQUENCY`，EXAM → 基础水平）；`diagnosisView` 下发 `DIAGNOSIS_GRID`（modules/states/selected）；`withPlaceholder` 统一自由输入出口
- `chat/stage/StageTexts`：`DIAGNOSIS_STATES`、`PRACTICE_FREQUENCY_ASK/OPTIONS`、`practiceFrequencyOk`
- `chat/stage/handler/AssessHandler`：SKILL 频率追问分支（`GoalType.parseOrNull(...).toPlanGoalType()` 判定场景，非字符串比较）+ 口语匹配兜底
- `dto/PlanContext`：第 7 字段 `practiceFrequency`（`from`/`toMap`）
- 前端：`chat/chatText.js`（`slotRows` 维度行 + `diagnosisSummary`）、`chat/StageControl.vue`（`DIMENSION` 维度 chips + `DIAGNOSIS_GRID` 三态网格）、`PlanPreviewStep.vue`（任务类型列 + 下发弹窗文案）

**端到端冒烟（本地库 + 真实应用）**

| 计划 | 场景 | 生成器 | 任务数 | 有 taskType | 编辑后 | 模板 | 状态 |
|---|---|---|---|---|---|---|---|
| 200 | 教资 EXAM（全流程） | LLM | 56 | 56（输入 20 / 做题 20 / 背诵 9 / 输出 7） | **56（未丢）** | `EXAM_PLAN` v2 | CONFIRMED |
| 201 | 教资 EXAM（全流程） | RULE | 60 | 0（预期，RULE 不产出类型） | 0 | — | CONFIRMED |
| 202 | SKILL（OTHER 入口） | LLM | 43 | — | — | `SKILL_PLAN` v2 | DRAFT，`goal_type=SKILL`、`exam_dimensions.practiceFrequency=隔日` |

- 计划 200 用 `PUT /api/plans/200` 改标题后复读：`taskType` 计数前后均 **56** —— 即 A4 回归点 3（编辑不丢类型）通过
- `llm_call_log` join `prompt_template`：计划 200 → `EXAM_PLAN v2`、计划 202 → `SKILL_PLAN v2`，`parse_success=1`、`final_source=LLM`
- 前端 `npm run build` 通过（仅 chunk 体积警告）
- `mvn test` 274 用例 0 失败 0 错误 1 跳过（较第二波 264 +10，零回归）

**本波明确不做**
- 考公（CIVIL_NATIONAL / CIVIL_SELECTION）铺配置行（四六级第四波、考研第五波已完成）
- 面试/全流程备考计划形态（话术拒绝已就位）→ 后续版本
- `plan/dispatch/`、`plan/replan/`、`RulePlanGenerator`、认证/RBAC → 全程零改动（红线 §9.1）

#### 收尾包落地状态（2026-12-06，backlog 三小修 + 30 用例 v2 基线）

**修 1 · subjects 空集防御**：`ChatSlotCodec.subjectsExcludingPassed` 不再"全空保留原列表"，纯过滤可返回空集；双拦截——主路径在 `ChatConfirmOps.setExamDimensions` 提交已过科目时判定（科目全集 = 学段收敛后的建议清单，与维度选项同源），全覆盖则清值重问、不推进（复用面试段拒绝模式），话术 `StageTexts.PASSED_COVERS_ALL`；兜底在 `PlanChatGenerateService.prepare` 落库前再查，命中则回跳 EXAM_PROFILE、零计划落库。新增 `PassedSubjectsGuardTest`（5 用例），`ExamTeacherScenarioTest` 旧断言随行为变更更新。

**修 2 · Flaky 时钟注入**：根因是 `ManualPlanService.checkin` 用墙钟校验"补记时间不得晚于当前时间"，测试硬编码当天 09:00 → 09:00 前跑必挂；`CheckinStatService.recalcRange/currentStreak` 各自取 `LocalDate.now()` 有跨午夜风险。两服务加 `Clock`（原构造器 `@Autowired` 委托系统时钟，新增带 Clock 构造器），`checkinRecalculatesAndWritesStatSnapshot` 固定 2026-06-15 12:00。附带坑：`CheckinStatServiceTest` 的 `@InjectMocks` 会选大构造器注入 null Clock，已改显式两参构造。另澄清：此前基线里的 `Skipped: 1` 是 `LlmBatchRunnerTest` 的 `-Dllm.batch=true` 门控，与本 flaky 无关。

**修 3 · 环境变量卫生**：`run.ps1` 加 `-Generator llm|rule` 参数（进程级显式指定），启动时打印生效取值与来源（参数 > 环境变量 > yml 默认 rule）；`time-planner/README.md` 加「生成器取值与冒烟注意」；本机用户级 `TIMEPLANNER_PLAN_GENERATOR` 已清除（需重启 IDE/终端生效）。

**回归**：`mvn test` 280 用例 0 失败 0 错误（274 → 280，+5 守卫 +1 v2 跑批器门控）。

**30 用例 v2 基线**：见《模块D-v2-30用例基线报告.md》；执行器 `LlmV2BatchRunnerTest`（串行，逐用例 CSV + 控制台汇总），统计 SQL `db/analysis_v2_baseline.sql`（只读可复现）。核心结果：**一次解析成功率 30/30=100%、最终可用率 100%、RULE 降级 0、FAILED 0**；计划级墙钟 P50=14.1s / P95=20.1s；token 均值 prompt 1098 / completion 3731；L2 触发集中在任务上限裁剪（3）与预算缩放（3 用例），增项告警为模块覆盖（7）与保底强度未落地（3/3 保底用例，已记为模板改进点）。

#### 第四波落地状态（2026-12-07，保底强度修复 + 四六级场景）

**A · 保底强度修复（EXAM_PLAN v3）**：模板第 6 条拆为 6.1~6.4——保底科目的任务条数合计须多于其余科目之和、被保底科目每条 priority 必须为 1、非保底科目最多 2 条且 priority=3（仅基础维持量）、附反例；分数档（如「550+ 冲高分」）按档反推模块正确率要求。`db/seed_prompt_exam_v3.sql` 入库（`is_active=0`）+ `db/seed_prompt_exam_activate_v3.sql` 激活，v1/v2 保留可回滚。

**L2 确定性检查（可做，已做）**：保底科目任务条数少于其余科目合计 → `目标强度未落地：保底科目任务 N 条，少于其余科目 M 条`。**并修正一处必然误报**：当保底科目已覆盖全部待考科目（E9/E13 因其余科目已通过而退化），保底语义等于"全过"，priority/任务量无从区分主次，跳过该项检查。

**B · 四六级（CET）**：`db/seed_exam_cet.sql` 两行（`CET_4`/`CET_6`，与 `resolveExamCode` 既有返回值一致，判型代码零改动）；维度声明 `intensity`（425 险过 / 500 稳妥 / 550+ 冲高分）与 `history`（没考过 / 425 以下 / 425~499 / 500~549 / 550+）；`diagnosis_modules` 三模块；`dialogue_budget=12`；syllabus 含 710 分制/425 及格/三阶段路径/真题方法论与三态锚点换算（`_meta` 顶层键恒定渲染，不按科目过滤）。

**通用维度扩展（约 30 行，零硬编码）**：`ChatSlotCodec` 增 `_dims` 容器（`K_DIMS`，键白名单正则 + 值 200 字 + 上限 8 项，并入 `exam_dimensions`）；`ExamDimensionFlow.isFilled/write` 的 `default` 分支改为读写通用容器；`ChatConfirmOps.setExamDimensions` 改为按 `config.dimensions()` 声明的键遍历。由此**任何新维度只需在配置里声明**（CET 的 `history` 即为此实现，无 CET 分支）。

**"四六级"歧义**：`ExamTypeService.cetAmbiguous` 剔除「四六级/46级」后再判断是否残留单场关键词；歧义时 `GoalDetailHandler` 追问一次（`StageTexts.CET_AMBIGUOUS_ASK`），不写槽位、不推进。

**SCORE_TARGET_RISKY**：L2 从 `intensity` 解析「三位数+」分数档（与考试无关的通用形态），目标分 ≥550 且剩余周数 ≤10 时仅记 warning，不改计划。

**回归**：`mvn test` 294 用例 0 失败（280 → +14：CET 11 + L2 3）。

**34 用例 v2 基线（追加 CET4×2 / CET6×2）**：见基线报告 §5；`一次解析成功率 34/34、最终可用率 100%、RULE 降级 0`；保底 3/3 用例（E5/E9/E13）不再出现"目标强度未落地"。

#### 第五波落地状态（2026-12-08，考研 POSTGRAD_DEFAULT）

**配置（纯新增 `db/seed_exam_kaoYan.sql`）**：`exam_code=POSTGRAD_DEFAULT`（与 `resolveExamCode` 既有返回值一致，判型代码零改动，考研从 UNSUPPORTED 变为可用）；`dimensions` 五键——`intensity`（稳过国家线 / 冲复试线 / 冲高分安全区）、`mathType`（不考数学 / 数学一 / 数学二 / 数学三）、`engType`（英语一 / 英语二）、`majorType`（统考 / 自命题）、`attempt`（首战 / 二战及以上）；`diagnosis_modules` 四模块（政治/英语/数学/专业课）；`dialogue_budget=14`；`subject_suggestion` 四项兜底。
`syllabus`：政治 100（马原/毛中特/史纲/思修法基/时政）、英语 100（完形/阅读/新题型/翻译/写作）、数学 150（高数/线代/概率，按卷种标注范围）、专业课 150 为 `placeholder`（统考给 408 四门框架，自命题提示粘贴院校大纲/参考书目，未获取真题时只排看书与框架）；`_meta` 写 500 分结构、12 月下旬初试、三阶段路径、每两周整卷模考方法论与"以院校官网为准"免责句。

**提示词（`EXAM_PLAN` v4）**：采用方案 ②——新增通用占位符 `{extraDimensions}`（键=值 串，由 `PlanContext.extraDims()` 从 `exam_dimensions` 中筛出非固定键、按键名排序拼接），一次打通考研四维与 CET `history`。考生目标区加「其它考试维度」行，领域约束新增第 11 条：11.1 不考数学则不生成数学任务、按卷种取舍范围；11.2 英语一/二按难度；11.3 自命题只能依据参考资料生成看书/框架、空参考资料禁止编造真题；11.4 统考按固定框架；11.5 二战及以上压缩基础期。**保底量化（v3 的 6.1~6.4）原样保留**。v1~v3 保留可回滚。

**实现成本**：`PlanContext` 加 `extraDimensions` 字段 + 19 参兼容构造器（既有调用点零改动）+ `extraDims()` 序列化 + `toMap` 一行，共约 20 行；无新增硬编码考试分支。

**回归**：`mvn test` 300 用例 0 失败（294 → +6：考研场景）。

**37 用例基线（追加 K1~K3）**：见基线报告 §6；`一次解析 37/37、最终可用 100%、RULE 降级 0`；K2（不考数学 / 自命题）计划中数学任务为 0。

#### 第六波落地状态（2026-12-08，冻结前小修）

**1 · 诊断网格跟科目走**（`DiagnosisHandler.gridModules`，约 20 行）：DIAGNOSIS 的网格成员不再由 `diagnosis_modules` 单方面决定。

判定规则（配置/用户声明驱动，无任何考试硬编码）：**已确认科目非空且与配置模块"同粒度"**（存在名称相等或互相包含，如 `英语`/`英语二`）→ 按科目问；**配置模块更细**（存在名称互不包含的模块集合，如教资 `综合素质` → `职业理念/法规/原理/能力`）→ 仍按配置问；**科目为空** → 回退配置。

> 偏离说明：任务书原文是"优先用科目、科目为空才回退配置"。按字面实现会让教资网格从 4 个学科模块变成 2 个科目（教资 `profile.subjects` 在 SUBJECT_CONFIRM 后非空），与"教资/CET 回归不变"的验收项冲突；因此加了"同粒度"判定，同时对 CET（同名）与考研（政治/英语二 与 政治/英语 互相包含）生效。`diagnosis_modules` 语义降为锚点文案来源。

**2 · `EXAM_PLAN` v5**：仅 11.3 末尾追加一句——"未提供真题/参考资料的科目，不得安排整卷模拟、自拟模拟卷类任务，检验环节以章节练习与错题复盘替代。"其余内容与 v4 一字不差；v1~v4 保留可回滚，当前 `v5=1`。K2 同参数定点重跑（planId 338）：专业课 17 条全部为教材通读/章节框架/章节练习/错题复盘，**无任何模拟卷类任务**。

**3 · 裸行下架**（`db/deactivate_bare_exam_config.sql`）：`PSC`/`NCRE_2`/`SOFT_TESTER`/`LEGAL_EXAM` 四行 `is_active=0`（其 dimensions/syllabus 均为 NULL），判型命中后回归 UNSUPPORTED 优雅拒绝且不再出现在 supportedExamList；铺数据波次再激活，回滚语句保留在脚本注释。

**回归**：`mvn test` 305 用例 0 失败（300 → +5：诊断网格动态用例）。

> 接手新场景（如考研）前阅读顺序：本文档 →《AI协作规范-接手指南.md》→ 教资场景已实现代码（参照样本）。

接入一个新 EXAM 考试类型的 checklist：

1. **配置**：`exam_type_config` 加行——三级目标名、科目结构（四级）、节级目录+分值权重、诊断模块清单；**同时声明本考试的专属维度集与取值**（学段/院校专业/备考段等是否出现、选项是什么——与教资不同是常态，Stage Handler 按此配置渲染，代码不硬编码）；**顺带声明本场景的对话轮数预算**（15 轮是教资场景的预算值，非全局真理；全局上限按各场景最大值取或按场景分别设，改上限是一行配置，无代码风险）
2. **判型**：确认三级目标名在 CHAT_GOAL_TYPE 白名单提示词的候选列表中（改提示词 v2 版本行）
3. **话术**：StageTexts 中该考试专属话术（有则加，无则走通用）
4. **校验**：跑 L2 校验增项（科目覆盖率/模块覆盖），确认配置数据能支撑
5. **测试**：对话层新场景单测 + 生成冒烟（RULE 模式可离线跑）
6. **验收**：9 阶段 → 方案卡 → 编辑 → 确认 → 排程全流程走通；llm_call_log 留痕正常
7. **纪律**：改骨架（槽位/模板/流程结构）必须同步改本文档对应章节（防文档漂移）；不碰 §9.1 红线文件

接入 SKILL 新技能：无需任何代码/配置，推荐项列表可选更新。

---

## 9. 红线与决策记录

### 9.1 工程红线（不可触碰）

- `plan/dispatch/`（贪心排程）与 `plan/replan/`（滚动重排）**零改动**——论文创新点，独立已验收
- 认证/RBAC 已验证代码禁改（2026-12-02 登录注册例外已记录，其余仍有效）
- 话术全进 StageTexts 不进模型；提示词全入库不硬编码；送 LLM 内容不含 userId/username（V9 脱敏）
- 权限码复用 plan:create/view/edit；新代码全进 `com.timeplanner.plan.*`

### 9.2 论文口径

- 系统称"基于 LLM"指**智能来源**（理解/抽取/方案生成全在 LLM），非"LLM 包办一切"；排程归确定性算法是**有依据的架构选型**（实测过 LLM 日期推算不可靠：漏周末/超预算/幻觉冲突），答辩标准答法见 2026-12-06 讨论记录
- 创新点收口三个：①LLM 自适应追问与跳步（人在回路，方案卡确认）②三层防线可靠性 ③LLM 意图层 + 贪心排程分工（可出对比实验数据）

### 9.3 已评估并砍掉的决策（防止后人重新踩）

| 决策 | 砍掉理由 |
|---|---|
| 混合型目标（封闭+开放） | 判定边界模糊（几乎所有目标都能论证成混合）；独立流水线成本翻倍。留展望：条目级类型标签复用双流水线 |
| 整层自适应重写（路线 B） | 离 W14 冻结时间不足；无兜底安全网；对话流无法确定性测试。路线 A 已覆盖 80% 用户价值 |
| 时段偏好维度 | 排程按日总量、一天内顺序不由排程器定，仅提示词软收益；轮数预算紧张 |
| LLM 自由联网检索 | 外部数据不可靠会污染计划；改为"系统先搜好喂给它"（定向 RAG）+ 考试知识库。定向 RAG 亦列为可选项 |
| LLM 负责记录与排计划（全自动 Agent） | 算术不可靠/不可验证/不可复现/输出截断/成本高。速记功能（NL2Task：用户说"周三开会"→写一条待办）属"LLM 理解"非"LLM 排程"，冻结后有余力可做 |

### 9.4 展望章节素材（论文"未来工作"）

1. 混合型目标：条目级类型标签 + 双约束合并生成
2. 整层自适应提问（真·动态流程）
3. 面试段备考规划（试讲练习/结构化题库）
4. 定向联网 RAG（生成前搜官方公告/大纲注入，带来源）
5. NL2Task 自然语言速记（独立入口，不掺计划主链路）
6. 按时段的细粒度日程感知（时段偏好 + 排程容量分布联动）

---

## 10. 验收（DoD）

1. 教资全流程（RULE 模式离线可跑）：9+ 阶段收集 → 方案卡 → **手动编辑** → 确认 → 排程出日历任务
2. 白名单外目标（如"学做菜"选了 EXAM 类 / "考 CPA"不在白名单）→ UNSUPPORTED 礼貌拒绝，不生成计划
3. 已过科目不产生任务；目标强度映射生效（保底科目 priority 上调）
4. L2 增项拦截测试：构造缺科目/全输入类任务的 PlanSuggestion → 校验不通过
5. 全量测试基线只增不减（120 → 130+）；模块 E 相关用例零回归
6. 提交按"纯新增 / 接入点修改"分仓

---

*v2 定稿于 2026-12-06；执行前如与实现冲突，以本文档为准并同步更新本文档。*
