# 模块D 增量需求：手动创建计划 + 自由编辑阶段/任务 + 清单打卡（补记时间）

> 产出时间：2026-12-04　**v2（口径修订）**
> 性质：**设计方案 + 给 Trae 的改动指令**，不含业务代码。按《AI协作规范-接手指南.md》口径，落地前先核对文件级清单。
> 适用：后端 `D:\Course\毕设\time-planner`，前端 `D:\Course\毕设\time-planner-web`

---

## v2 改了什么（先看这条）

你补了一句：**「手动创建的计划也要计入该日期完成率/热力日历，计划完成率和热力日历的时间取决于打卡当天或者补记的时间」**。

这句话把 v1 的 Q2 裁决（纯清单、不写 `daily_task`、不进统计）**推翻了**。核实代码后的硬事实是：

> 本系统里「按日完成率」和「热力日历」**是同一套数据、同一个入口**——
> `CheckinStatService.computeDayStat(userId, date)` 只查 `daily_task WHERE user_id=? AND task_date=?`，
> 算出 `DONE / 总数`，快照落 `checkin_stat`；热力日历（`checkinSummary`）直接读这张快照表的月度行。
> **没有任何别的表能影响这两个统计。** 所以「计入完成率/热力日历」= 打卡时必须往 `daily_task` 写一行，别无他路。

你又选了「**显示**」——这条打卡记录会同时出现在任务待办页和打卡月历里。

所以手动计划的最终形态不是「纯清单」，而是 **「不预先排期、打卡那一刻按需落账」**：

| | AI 计划（老路） | 手动计划（新形态） |
|---|---|---|
| 确认时 | 贪心排期，把未来任务**预先铺满**到各日 `daily_task`（TODO） | 只推状态到 CONFIRMED，**一条 `daily_task` 都不生成** |
| 打卡时 | 把已铺好的那条改成 DONE | **按需生成一条 DONE 投影**，`task_date` = 打卡当天或补记那天 |
| 完成率/热力日历归属日 | 排期那天 | **打卡当天 / 补记时间**（你这次要的） |
| 待办页 | 可打卡 | **只读**（防止和计划页状态打架） |

一句话：老路是「先排期、后打卡」，新路是「不排期、打一次卡记一天」。

---

## 一、口径表（v2 定稿）

| # | 问题 | 结论 |
|---|---|---|
| Q1 | 新建入口 | **双路径并存**；点「新建学习计划」先弹**二选一**（手动自己计划 / AI 帮我制定） |
| Q2 | 排期联动 | ~~纯清单不写 daily_task~~ → **不预先下发排期；打卡时按需生成一条 DONE 投影**，计入该日完成率与热力日历 |
| Q3 | 补记口径 | **日期 + 时刻**，默认当前时间，可改任意过去时间点；归属日取补记时间的日期部分 |
| Q4 | 确认后编辑 | **增量同步**：改名/改时长只更文字不动状态；新增任务进 PENDING；只删未完成任务；已完成的保留 |
| Q5 | 打卡记录在待办页 | **显示**，但设为**只读**（禁止在那儿撤销/跳过/删除/改状态） |

### 必须讲清的三分法（三个「率」不是一回事，别让 Trae 混）

1. **计划内进度条**（列表卡片 / 详情页「已完成 X / Y 项任务」）= `已打卡任务数 / 总任务数`。
   与日期无关，勾选即 +1。走 `/plans/{id}/progress`，但**后端要为 MANUAL 计划单独算**（见 4.3）。
2. **按日完成率**（首页「本周计划 %」、待办页今日完成率、统计页柱状图）= `checkin_stat` 快照，
   由当天 `daily_task` 的 `DONE / 总数` 决定。手动计划打卡就在这天 +1 分子 +1 分母。
3. **热力日历**（打卡月历档位、连续天数）= 同一张 `checkin_stat` 快照，只保留「有任务的日子」。

**归属规则**：2 和 3 的日期 = 打卡当天（`now()` 的日期）或补记时间的日期；补记到过去某天，那天就亮。
**未打卡的手动任务不占任何一天的分母**——这是「不预先下发」保留下来的部分，手动计划不会拉低任何一天的完成率。

> 副作用提醒：`recalcRange(fromDate)` 会从 `fromDate` 一路重算到今天，**连带改写之后所有日期的连续成功天数（streak）**。补记历史打卡改变历史 streak 是合理的，但补到很久以前会重算很多天，别放开到「任意年份」。

---

## 二、现状摸底（每个显示数据都核到真实字段）

### 后端
- `StudyPlanService.create()` → 落 `GENERATING` + 异步生成 → `DRAFT`。手动创建**不能走这条**（强制 `weeklyHours / baseLevel / subjects` 且触发生成）。
- `StudyPlanService.updateTree()` + `PlanTreeService.replaceTree()` → DRAFT 全量替换，仅 DRAFT、删旧插新会丢状态。手动计划必须新开增量接口。
- `PlanTask` 状态常量齐（`PENDING / DISPENSED / DONE / DELAYED / CUT / ARCHIVED`），**但没有完成时间列**（只有 `dispensed_date`）；`DailyTask` 才有 `completed_at`。
- `DispatchService.progress()` 的 `completionRate = done / dispensed`（`dispensed = DISPENSED + DONE`）。手动任务不走下发、状态是 PENDING/DONE → 打过卡就是 100%、没打过卡分母为 0 → **两种都不对，必须加 MANUAL 分支**。
- `StudyPlan` / `PlanVO` / `PlanDetailVO` **没有创建方式字段**，无法分流。
- **`daily_task` 关键约束**：`uk_plan_task_date(plan_task_id, task_date)` 唯一键；`source VARCHAR(20)` 现值 `MANUAL / PLAN`；`@TableLogic deleted`。
  `DailyTaskUpsertMapper` 注释里明确写了坑：**唯一键不含 deleted，逻辑删过的行仍占位，`INSERT ... ON DUPLICATE KEY` 会静默失败**，必须先 `revive`。改补记日期 / 撤销后重新打卡同日都会踩。
- `DailyTaskService.changeStatus()` 的「计划任务回流」只对 `source = 'PLAN'` 生效 → **用新 source 值就能天然避免回流污染 plan_task 状态**。
- `CheckinStatService.recalcRange(userId, fromDate)` 是 public，注释要求「必须在任务变更的同一事务内调用」；只算 `[fromDate, today]`，未来日期不产生快照（所以补记不能晚于今天）。
- 00:30 补发、暂停/重排的清理 SQL 都带 `source='PLAN'` 或 `status='DISPENSED'` 条件，用独立 source 值后**手动投影不会被误卷进去**。

### 前端
- `StudyPlanView.vue`：`mode = list | create | generating | preview | dispatch | detail`；「新建学习计划」直接 `mode='create'` → `GoalFormStep.vue`；空态另有「表单创建」和「和 AI 制定第一份计划」→ `/plan-chat`。
- `GoalFormStep.vue`（老表单）、`PlanPreviewStep.vue`（**已有增删阶段/任务/改字段的交互骨架**）保持给 AI 路径用。
- `PlanDetailView.vue`：阶段折叠卡片 + 任务行 `.pd-check` / `isDone` / `phasesWithState.doneCount` **已经画好**（就是截图1/2）。但 `onTaskClick` 是 `goDaily` 跳到待办页打卡，`canClickTask` 要求 CONFIRMED 且非 PENDING → 手动任务恒 PENDING 会点不动。进度信息行读的是 `progress.doneCount / progress.dispensedCount / progress.completionRate`（后端 `/plans/{id}/progress`），**不是前端自算**。
- `DailyTaskView.vue`：`onToggle / onSkip / onRestore / onDelete` 都调 `changeDailyTaskStatus(row.id, ...)`，没有按 source 做只读判断。
- `DailyTaskVO` 已有 `source` 字段，新 source 值能透传到前端。
- 复用：`src/styles/shiguang.css`、`.sg-card` / `.sg-btn`、`components/sg/SgIcon.vue`，背景由 MainLayout 统一提供。

---

## 三、设计方案

### 3.1 数据模型（2 列 + 1 个新枚举值，不动 `daily_task` 表结构）

**`study_plan` 加 `create_mode`**（区分计划形态，默认兼容存量）：

```sql
ALTER TABLE `study_plan`
  ADD COLUMN `create_mode` VARCHAR(16) NOT NULL DEFAULT 'AI_GENERATED'
  COMMENT '创建方式：AI_GENERATED(表单/对话生成,会下发排期) / MANUAL(手动清单,打卡时按需落账)';
```

**`plan_task` 加 `completed_at`**（计划页「补记于 X 月 X 日」的权威来源）：

```sql
ALTER TABLE `plan_task`
  ADD COLUMN `completed_at` DATETIME NULL
  COMMENT '打卡完成时间（进入DONE写入，撤销清空，可补记为过去时刻）';
```

**`daily_task.source` 新增取值 `MANUAL_PLAN`**（VARCHAR(20) 够长，**不用改列、不用 CHECK**）。
为什么不复用 `PLAN`：① `DailyTaskService` 的回流逻辑会自动把 plan_task 改成 DISPENSED，破坏清单状态；② 暂停/重排/00:30 补发的 SQL 都按 `source='PLAN'` 扫，会把手动投影误删误补。新值天然隔离。

> 迁移 SQL 用 `db/schema_manual_plan.sql`，照抄 `schema_auth_email.sql` 的 `information_schema` 预检 + 存储过程幂等写法；加列在任何依赖它的语句之前（列不存在时 SELECT 报 1054）。

### 3.2 状态机

```
[新建·手动] → 直接落 DRAFT(create_mode=MANUAL, generator=MANUAL)，不经过 GENERATING、不调 LLM
            → 自由编辑阶段/任务（DRAFT 也走增量接口）
            → 「确认目标计划」→ CONFIRMED（只推状态，不调 DispatchService，不生成 daily_task）
            → 勾选打卡 → 生成一条 DONE 投影（task_date = 打卡/补记日）+ 重算 checkin_stat
            → 撤销打卡 → 逻辑删投影 + 重算；改补记时间 → 移动投影日期 + 重算两个日期
            → 可继续增删任务（CONFIRMED 可编辑）；已 DONE 的任务禁止删除
            → 全部完成 → COMPLETED（可选，或留 CONFIRMED）
```

### 3.3 接口设计（全部新增，老接口一个字不动）

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| POST | `/api/plans/manual` | 创建手动计划（标题+截止日+可选阶段任务树），直接返回 `PlanDetailVO(DRAFT)` | `plan:create` |
| POST | `/api/plans/{id}/confirm-manual` | `DRAFT → CONFIRMED`，仅状态推进，不下发 | `plan:edit` |
| PUT | `/api/plans/{id}/manual-tree` | 增量同步阶段/任务树（DRAFT + CONFIRMED 可用） | `plan:edit` |
| PUT | `/api/plans/{id}/tasks/{taskId}/checkin` | 打卡 / 撤销 / 补记时间 | `plan:edit` |

**`ManualPlanCreateRequest`**（别复用 `PlanCreateRequest`，它一堆 `@NotNull` 会挡住）：
```
title @NotBlank @Size(100)；deadline @NotNull LocalDate；goalType 可选默认 EXAM；categoryId 可选
phases[] 可选（可空树，先建空壳）；Phase: name @NotBlank、goal 可选、tasks[] 可选
Task: title @NotBlank @Size(200)、estMinutes 默认 60（允许 1~480）、subject/completionCriteria/priority 可选
```

**`ManualTreeUpdateRequest`**：`phases[]` 每项可带 `id`（有=更新，无=新增），内嵌 `tasks[]` 同样可带 `id`；另带 `removePhaseIds[]`、`removeTaskIds[]`。校验放宽：不跑 `PlanRuleValidator` 的预算/任务数校验、不套 30~180 分钟硬约束。

**`CheckinRequest`**：
```
status        DONE | PENDING
completedAt   LocalDateTime，可空（空 = now()）；@JsonFormat(pattern="yyyy-MM-dd HH:mm:ss")
```
服务端约束：`getOwned` 归属校验、`create_mode=MANUAL`、`status=CONFIRMED`、任务属当前版本；`completedAt` 不许晚于 `now()`；幂等。

**打卡写投影的核心逻辑**（`ManualPlanService.checkin`，`@Transactional`）：
1. `plan_task`：`status=DONE` + `completed_at=completedAt`（撤销则回 PENDING + 清空）。
2. 算出 `statDate = completedAt.toLocalDate()`。
3. Upsert 一条 `daily_task` 投影（`source='MANUAL_PLAN'`、`plan_task_id`、title/estMinutes/priority 从 plan_task 带、`status='DONE'`、`completed_at`、sort_order）。
   **必须用 `ON DUPLICATE KEY UPDATE deleted=0, ...` 处理逻辑删过的行复活**，否则撤销后同日重新打卡会静默失败。
4. 同一事务末调 `checkinStatService.recalcRange(userId, statDate)`。
5. 撤销：逻辑删该投影（`deleted=1`），`recalcRange(userId, 原投影的 task_date)`。
6. 改补记日期：查旧投影 → 旧日期 ≠ 新日期则逻辑删旧 → upsert 新 → `recalcRange(userId, min(旧,新))`。一个任务最多一条投影。

**`StudyPlanService.progress()` 加 MANUAL 分支**（AI 分支一行不动）：
```
create_mode=MANUAL 时：
  totalTasks = 当前版本非 ARCHIVED 任务数
  doneCount  = DONE 数
  dispensedCount = totalTasks     ← 让详情页「已完成 X / Y 项任务」直接对上截图1
  completionRate = done / total
  delayedCount/pendingCount 照实填，nextTaskTitle = 第一条 PENDING 标题
```
这样列表卡片和详情页的进度条**前端都不用改**，自然正确。

**VO 新增字段**：`PlanVO.createMode`（`from()` 里赋值）、`PlanDetailVO` 继承它、`TaskVO.completedAt`；`StudyPlanService.detail()` 补这两个字段的映射。

### 3.4 新建入口二选一

点「新建学习计划」（含空态「表单创建」）→ 弹两张 `.sg-card`：

| 选项 | 去向 |
|---|---|
| 手动自己计划 | `mode='manual'` → `ManualPlanEditor.vue` |
| AI 帮我制定 | 现有 `mode='create'` → `GoalFormStep.vue`；空态「和 AI 制定第一份计划」仍指 `/plan-chat` |

### 3.5 手动编辑器（截图1）

顶部：目标标题（必填）、考试/截止日期（必填）、目标类型（默认 EXAM）。
阶段卡：默认 1 个空阶段；主分类名称就地可改、阶段目标选填、「+ 添加任务 / 删除阶段 / + 添加阶段」。
任务行：标题（必填）、预估时长（默认 60，1~480）、科目/完成标准/优先级（折叠选填）、删除。
交互骨架照搬 `PlanPreviewStep.vue` 的 `addPhase/removePhase/addTask/splice`，换成拾光卡片风（不用 `el-table`）。
底部：「保存草稿」/「确认目标计划」（首次 `createManualPlan` → `updateManualTree` → `confirmManualPlan` → 跳详情）。

### 3.6 确认后打卡（截图2）

`PlanDetailView.vue` 判定 `plan.createMode === 'MANUAL'` 时切「清单模式」：

- 任务勾选框**可点**（`canClickTask` 对 MANUAL 恒 true）；`onTaskClick` **不再 `goDaily` 跳走**，改为打开「完成时间」弹窗。
- 未完成 → 弹窗 `el-date-picker type="datetime"`，默认当前时间，允许选过去任意时刻（禁未来）→ 调 `checkinPlanTask(planId, taskId, { status:'DONE', completedAt })` → 刷新详情。
- 已完成 → 点击撤销（`status:'PENDING'`），建议二次确认；`completedAt` 由后端清空、投影逻辑删。
- 已完成行：现成 `.done` 删除线灰字，右侧补一小字「补记于 MM-DD HH:mm」（取 `t.completedAt`）。
- 已完成任务**不显示删除按钮**；改名/改时长允许，但要**同步更新投影的 title/estMinutes**，否则待办页显示旧标题。
- 进度条仍读后端 `/plans/{id}/progress`（后端 3.3 的 MANUAL 分支已修正口径），前端不自算。
- 隐藏：右栏「接下来」「本周计划」、底部「完整排期时间线」、三点菜单里的下发预览/暂停/恢复/重新排期/参数调整/滚动重排。保留「编辑」→ 回 `ManualPlanEditor`（CONFIRMED 也能改）。

### 3.7 待办页只读（Q5）

`DailyTaskView.vue` 对 `row.source === 'MANUAL_PLAN'` 的任务：
- 禁用勾选、跳过、恢复、删除、编辑、拆分、顺延、缩短时长等所有操作入口，勾选框置灰；
- 显示为已完成的只读行，副标题带上「来自手动学习计划」，点它可跳到对应计划详情（`planId` 已在 `DailyTaskVO` 里）；
- **提示语**：「这条记录请到学习计划页打卡/撤销」。
- 后端用独立 source 值后，`DailyTaskService` 的回流逻辑不会污染 plan_task；前端只读挡住 UI 即可。
  **已知边界**：绕过前端直接调 `PUT /daily-tasks/{id}/status` 仍可改这行，会造成待办页与计划页短暂不一致。dev/毕设演示够用；prod 建议在 `DailyTaskService.changeStatus()` 开头加一道 `MANUAL_PLAN` 拦截（会动到该文件，本次不列进必做）。

### 3.8 归属与红线

- 一切操作按 JWT 的 `currentUserId`，`getOwned` 校验，不信前端传 userId。
- 新代码全进 `com.timeplanner.plan.*` 下**新增**类；新 Mapper 放 `com.timeplanner.plan.mapper`（**已在 `@MapperScan` 白名单**），别新建 mapper 包。
- 权限码复用 `plan:create / plan:view / plan:edit`，**不动 RBAC 种子 SQL**。
- **禁改**：认证/RBAC（`AuthController`/`JwtUtil`/`CryptoConfig`/`PermissionInterceptor`/`RbacService`）、`DispatchService`、`ReplanService`、`DailyTaskService`（除 3.7 标注的可选加固）、老 `PUT /plans/{id}` 与 `POST /plans/{id}/confirm`、`PlanCreateRequest`、`PlanTreeUpdateRequest`、`PlanTreeService`。

---

## 四、文件级改动清单（Trae 落地前逐项确认）

### 后端 `time-planner`（9 新增 / 5 修改）

**新增**
1. `src/main/resources/db/schema_manual_plan.sql` — 幂等迁移：`study_plan.create_mode` + `plan_task.completed_at`；注释说明 `daily_task.source` 新取值 `MANUAL_PLAN`（不改列）
2. `plan/dto/ManualPlanCreateRequest.java`
3. `plan/dto/ManualTreeUpdateRequest.java`
4. `plan/dto/CheckinRequest.java`
5. `plan/mapper/ManualPlanProjectionMapper.java` — 投影的 upsert（含复活）、逻辑删、按 planTaskId 查、同步 title/estMinutes
6. `plan/service/ManualPlanService.java` — 创建/确认/增量树/打卡；注入 `CheckinStatService` 同事务调 `recalcRange`
7. `plan/controller/ManualPlanController.java` — 4 个新路由
8. `plan/service/PlanTreeIncrementalService.java`（或并入 6）— 增量增删改 + 「DONE 不可删」
9. `src/test/java/com/timeplanner/plan/service/ManualPlanServiceTest.java` — 至少 9 例（见第六段验收）

**修改（只加字段 / 只加分支，不动老逻辑）**
10. `plan/entity/StudyPlan.java` — `createMode` + 两个常量
11. `plan/entity/PlanTask.java` — `completedAt`（`LocalDateTime`）
12. `plan/dto/PlanVO.java` — `createMode` + `from()` 赋值
13. `plan/dto/PlanDetailVO.java` — `TaskVO.completedAt`
14. `plan/service/StudyPlanService.java` — `detail()` 补 `setCreateMode / setCompletedAt`；`progress()` **加 MANUAL 分支**（AI 分支原样）

> `DailyTask.java` 不用改（新 source 值用字符串常量放在 `ManualPlanService` / 前端判断里）。

### 前端 `time-planner-web`（2 新增 / 5 修改）

**新增**
1. `src/views/plan/ManualPlanEditor.vue` — 二选一后的手动编辑器
2. （可选）`src/views/plan/ManualCheckinDialog.vue` — 补记时间弹窗，也可内联进 PlanDetailView

**修改**
3. `src/api/plan.js` — 加 `createManualPlan / confirmManualPlan / updateManualTree / checkinPlanTask`
4. `src/views/StudyPlanView.vue` — 新建按钮改弹「手动 / AI」二选一；`mode` 加 `'manual'`；`sg-mode-shell` 挂 `ManualPlanEditor`
5. `src/views/plan/PlanDetailView.vue` — MANUAL 分支：勾选可点 + 打卡弹窗 + 补记时间展示 + 隐藏下发菜单（**进度条不用改**）
6. `src/views/DailyTaskView.vue` — `MANUAL_PLAN` 来源任务只读（Q5）
7. `src/router/index.js` — 本方案走 `mode` 内联，**不需要改**

> 构建坑：`vite.config.js` 没有 `@` 别名，SFC 资源写相对路径；构建日志查 `didn't resolve`；构建前把 `dist` 用 `Move-Item` 挪走，否则 safe-delete shim 拦 `vite build`。

---

## 五、给 Trae 的改动提示词（可直接复制，分 3 段喂）

### 【第 1 段 · 后端数据层与接口】

```
你在 Spring Boot 3.5 + MyBatis-Plus 项目 D:\Course\毕设\time-planner 里干活。
需求：给「学习计划」新增第三种形态「手动清单计划」——用户自己填目标标题和考试/截止日期，
自由增删阶段（如"基础巩固期"）和阶段内任务，确认后直接在任务列表勾选打卡，打卡可补记过去的日期+时刻。

【最重要的口径】这种计划【不预先排期下发】：确认时不生成任何 daily_task；
但【打卡那一刻必须按需生成一条已完成的 daily_task 投影】，因为本系统的按日完成率与热力日历
都只认 daily_task：CheckinStatService.computeDayStat(userId, date) 查的是
"daily_task WHERE user_id=? AND task_date=?" 的 DONE/总数，快照落 checkin_stat，热力日历读这张表。
归属日期 = 打卡当天或补记时间的日期部分。撤销打卡要逻辑删投影并回滚重算，改补记日期要移动投影。
未打卡的任务不占任何一天的分母。现有 AI 表单生成 / AI 对话生成两条链路【完全不许动】。

严格按下面做，先给文件级清单再落地：

一、DDL（新增 db/schema_manual_plan.sql）
- 照抄 db/schema_auth_email.sql 的 information_schema 预检 + 存储过程幂等写法
- study_plan 加 create_mode VARCHAR(16) NOT NULL DEFAULT 'AI_GENERATED'
- plan_task 加 completed_at DATETIME NULL
- 在注释里说明：daily_task.source 新增取值 'MANUAL_PLAN'，表结构不用改（VARCHAR(20) 够长、无 CHECK）
- 【注意】加列语句必须在任何依赖该列的语句之前，否则列不存在时 SELECT 报 1054

二、实体/VO（只加字段）
- StudyPlan.java：private String createMode；常量 CREATE_MODE_MANUAL="MANUAL"、
  CREATE_MODE_AI_GENERATED="AI_GENERATED"
- PlanTask.java：private java.time.LocalDateTime completedAt
- PlanVO.java：createMode 字段 + getter/setter + from(StudyPlan) 里赋值
- PlanDetailVO.java：TaskVO 加 completedAt
- StudyPlanService.java 的 detail()：补 vo.setCreateMode(...) 和任务 VO 的 setCompletedAt(...)
  【除此之外不许改这个文件的其他逻辑，除了下面第四条的 progress 分支】

三、新增 DTO（不要复用 PlanCreateRequest / PlanTreeUpdateRequest，它们的 @NotNull 和
   30~180 分钟校验会挡住手动场景）
- ManualPlanCreateRequest：title @NotBlank @Size(100)、deadline @NotNull LocalDate、
  goalType 可选默认 EXAM、categoryId 可选、phases[] 可选可空
    Phase: name @NotBlank、goal 可选、tasks[] 可选
    Task : title @NotBlank @Size(200)、estMinutes 默认 60（允许 1~480）、
           subject/completionCriteria/priority 可选
- ManualTreeUpdateRequest：phases[] 每项可带 id（有=更新，无=新增），内嵌 tasks[] 同样可带 id；
  另带 removePhaseIds[]、removeTaskIds[] 两个可选列表
- CheckinRequest：status（DONE/PENDING）、completedAt（LocalDateTime，可空；空则服务端取 now()），
  加 @JsonFormat(pattern="yyyy-MM-dd HH:mm:ss")

四、StudyPlanService.progress() 加 MANUAL 分支（AI 分支一行不动）
- create_mode=MANUAL 时：totalTasks=当前版本非 ARCHIVED 任务数，doneCount=DONE 数，
  dispensedCount=totalTasks（这样详情页"已完成 X / Y 项任务"显示正确），
  completionRate=done/total*100（2 位小数），delayed/pending 照实，nextTaskTitle=第一条 PENDING 标题
- 原 AI 分支保持原样，不要改 DispatchService.progress()

五、新增 ManualPlanProjectionMapper（放 com.timeplanner.plan.mapper —— 这个包已在
   @MapperScan 白名单里；别新建 mapper 包，否则启动 UnsatisfiedDependency）
- 投影 upsert（务必用 ON DUPLICATE KEY UPDATE 处理逻辑删过的行复活，见下方模板）
- 按 plan_task_id 查当前未删投影（取 task_date、status、id）
- 逻辑删投影（deleted=1）
- 同步投影的 title / est_minutes（已打卡任务改名/改时长时用）
- 模板（MyBatis 注解 SQL）：
  INSERT INTO daily_task
    (user_id, task_date, title, source, plan_task_id, est_minutes, priority,
     status, completed_at, sort_order, deleted)
  VALUES
    (#{userId}, #{taskDate}, #{title}, 'MANUAL_PLAN', #{planTaskId}, #{estMinutes},
     #{priority}, 'DONE', #{completedAt}, #{sortOrder}, 0)
  ON DUPLICATE KEY UPDATE
    deleted=0, status='DONE', completed_at=VALUES(completed_at),
    title=VALUES(title), est_minutes=VALUES(est_minutes), updated_at=NOW()
- 【坑】uk_plan_task_date(plan_task_id, task_date) 唯一键不含 deleted 列，
  撤销后同日重新打卡会命中 deleted=1 的旧行；纯 INSERT 会静默失败，必须靠上面的复活写法

六、新增 PlanTreeIncrementalService（放 com.timeplanner.plan.service）
- 复用现成的 PlanPhaseMapper / PlanTaskMapper
- 有 id 只 UPDATE 文字列（name/goal/subject/title/estMinutes/priority/completionCriteria），
  【绝对不许覆盖 status、dispensed_date、completed_at】
- 无 id 则 INSERT，status 固定 PENDING；阶段 seq 按数组顺序重排
- 删除：removeTaskIds 只允许删 status=PENDING 的行，遇 DONE 抛 BizException(1013,"已完成任务不可删除")；
  阶段下若有 DONE 任务则整阶段不许删
- 已 DONE 任务被改名/改时长后，调 ProjectionMapper 同步投影的 title/est_minutes
- 全部 @Transactional；删行沿用 PlanTreeService "先查主键再 deleteBatchIds" 模式，避免空结果 gap lock 死锁

七、新增 ManualPlanService + ManualPlanController（路由挂 /api/plans 下）
- 注入 StudyPlanMapper、PlanPhaseMapper、PlanTaskMapper、PlanTreeIncrementalService、
  ManualPlanProjectionMapper、CheckinStatService
- POST /plans/manual：直接落 DRAFT，create_mode=MANUAL，generator="MANUAL"，currentVersion=1，
  【不经 GENERATING、不触发生成线程池、不调 LLM】；返回 PlanDetailVO
- POST /plans/{id}/confirm-manual：校验归属(getOwned)、create_mode=MANUAL、status=DRAFT，
  只把 status 改成 CONFIRMED。【绝对不许调用 DispatchService / confirmAndDispatch / 任何装填逻辑】；幂等
- PUT /plans/{id}/manual-tree：允许 DRAFT 和 CONFIRMED（PAUSED/COMPLETED 抛 1009），调增量 service
- PUT /plans/{id}/tasks/{taskId}/checkin（@Transactional，核心）：
  * 校验归属、create_mode=MANUAL、status=CONFIRMED、taskId 属本计划且 version=currentVersion
  * status=DONE：completedAt 取请求值或 now()，【不许晚于 now()】；
    statDate = completedAt.toLocalDate()；
    plan_task 写 status=DONE + completed_at；upsert 一条 MANUAL_PLAN 的 DONE 投影；
    同事务末调 checkinStatService.recalcRange(userId, statDate)
  * status=PENDING（撤销）：plan_task 回 PENDING + completed_at 置 NULL；
    逻辑删该任务的投影；取【原投影的 task_date】调 recalcRange(userId, 原日期)
  * 改补记日期：先查旧投影 task_date，若与 statDate 不同则逻辑删旧投影，再 upsert 新日期，
    最后 recalcRange(userId, min(旧日期, 新日期))（一次覆盖两边）
  * 一个任务最多一条投影；幂等；返回更新后的 PlanDetailVO
- 权限注解复用 plan:create / plan:view / plan:edit，【不改 RBAC 种子、不改认证代码】

八、单测 ManualPlanServiceTest（至少 9 例；Mockito 校验 BaseMapper.insert 要写 any(StudyPlan.class)
   否则 insert(T)/insert(Collection) 二义）
  1 创建直落 DRAFT 且不经 GENERATING
  2 确认后 daily_task 无任何新增（不预先下发）
  3 打卡生成一条 source=MANUAL_PLAN、status=DONE、task_date=补记日期的投影
  4 打卡后 recalcRange 被调用且参数为该日期；checkin_stat 该日快照 done+1
  5 补记到 3 天前 → 那天热力日历有快照、今天不新增
  6 撤销打卡 → 投影逻辑删、plan_task 回 PENDING、completed_at 清空、原日期重算
  7 改补记日期（旧→新）→ 旧投影删、新投影建、从较早日期重算
  8 撤销后同日重新打卡 → 靠 ON DUPLICATE KEY 复活，不报唯一键冲突、不产生第二行
  9 MANUAL 计划 progress() 返回 done/total 口径；DONE 任务不可删；改名同步投影标题

不许动的文件（红线）：AuthController、JwtUtil、CryptoConfig、PermissionInterceptor、RbacService、
DispatchService、ReplanService、DailyTaskService、StudyPlanController、老的 PUT /plans/{id} 与
POST /plans/{id}/confirm、PlanCreateRequest、PlanTreeUpdateRequest、PlanTreeService、DailyTask.java。
跑测试用 PowerShell 让 IDEA 自带 JBR 直调 Maven Launcher（mvn shell 脚本 + 中文 -f 路径在本机不可用），
三个 -D 参数缺一不可。做完报告改了哪些文件、测试结果。
```

### 【第 2 段 · 前端新建入口与手动编辑器】

```
你在 Vue 3 + Element Plus 项目 D:\Course\毕设\time-planner-web 里干活，UI 沿用「拾光笔记」风。
前提：后端第 1 段已完成，新增 4 个接口：
  POST /plans/manual  创建（返回 PlanDetailVO，status=DRAFT）
  POST /plans/{id}/confirm-manual  确认（不预先下发）
  PUT  /plans/{id}/manual-tree  增量同步阶段/任务树
  PUT  /plans/{id}/tasks/{taskId}/checkin  打卡/撤销 + 补记时间
  PlanVO / PlanDetailVO 新增 createMode 字段，TaskVO 新增 completedAt

一、src/api/plan.js 加 4 个方法（照现有 request 封装写法）：
  createManualPlan(data)、confirmManualPlan(id)、updateManualTree(id, data)、
  checkinPlanTask(id, taskId, data)

二、src/views/StudyPlanView.vue
- 「新建学习计划」按钮和空态「表单创建」按钮：点击不再直接 mode='create'，改为弹出
  「二选一」小卡片（两张 .sg-card）：
    手动自己计划 → mode='manual'，挂载 ManualPlanEditor
    AI 帮我制定   → 保持原来 mode='create' → GoalFormStep.vue
  空态「和 AI 制定第一份计划」继续指向 /plan-chat，不动
- mode 增加 'manual'；sg-mode-shell 里加 ManualPlanEditor 分支
- 【不要改】列表页统计卡、甘特、周负荷、最近调度横幅的逻辑。手动计划的投影只出现在
  打卡/补记那天且是 DONE，不进甘特（甘特读 schedule 的 dispensedDate，手动任务为 null）是预期行为

三、新建 src/views/plan/ManualPlanEditor.vue
- 复用 src/styles/shiguang.css 的 .sg-card / .sg-btn、components/sg/SgIcon.vue，
  背景由 MainLayout 统一提供，【不要自己铺背景图】
- 顶部：目标标题（必填）、考试/截止日期（el-date-picker，value-format="YYYY-MM-DD"，必填）、
  目标类型可选（默认 EXAM）
- 阶段区：默认 1 个空阶段；每张阶段卡 = 就地可编辑的主分类名称（如"基础巩固期"）
  + 阶段目标（选填）+「+ 添加任务」「删除阶段」「+ 添加阶段」
- 任务行：标题（必填）、预估时长（默认 60，1~480）、科目/完成标准/优先级（折叠选填）、删除
- 交互骨架照搬 src/views/plan/PlanPreviewStep.vue 的 addPhase/removePhase/addTask/splice，
  换成拾光卡片风，不要用 el-table
- 底部：「保存草稿」（updateManualTree，留本页）和「确认目标计划」
  （首次 createManualPlan 拿 id → updateManualTree → confirmManualPlan → 跳详情页）
- 编辑已存在的 DRAFT/CONFIRMED 计划时，从 getPlan(id) 回填，带上每个 phase/task 的 id

四、构建注意：vite.config.js 没有 @ 别名，SFC 里引用资源一律写相对路径（如 ../assets/x），
  构建日志专门查 "didn't resolve" 行。构建前把 dist 用 Move-Item 移走，
  否则 dist/assets 超 50 文件时 safe-delete shim 报 SAFE_DELETE_BULK_CONFIRM_REQUIRED。

不许动：GoalFormStep.vue、PlanPreviewStep.vue、router/index.js、api/dailyTask.js、
认证与登录注册相关文件。做完报告改了哪些文件 + 构建是否通过。
```

### 【第 3 段 · 详情页打卡 + 待办页只读 + 联调验收】

```
继续在 D:\Course\毕设\time-planner-web 干活。目标：手动清单计划确认后，在详情页任务列表直接勾选
打卡，可补记打卡时间（默认当前，允许选过去日期+时刻）；打卡记录会出现在任务待办页和热力日历里，
在待办页设为只读。

改两个文件：src/views/plan/PlanDetailView.vue 和 src/views/DailyTaskView.vue。

一、PlanDetailView.vue 判定 plan.createMode === 'MANUAL' 时进入「清单模式」，
    【原来 AI 计划的显示与跳转逻辑一行都不许改】
- canClickTask：MANUAL 恒为 true（原逻辑要求 CONFIRMED 且非 PENDING，手动任务恒 PENDING 会点不动）
- onTaskClick：MANUAL 时【不要 goDaily 跳 /daily-task】，改为打开「完成时间」小弹窗
- 未完成 → el-date-picker type="datetime" value-format="YYYY-MM-DD HH:mm:ss"，默认当前时间，
  允许选任意过去时刻（限制不能选未来）→ 调 checkinPlanTask(planId, taskId,
  { status:'DONE', completedAt }) → 刷新详情
- 已完成 → 点击撤销（{ status:'PENDING' }），给二次确认；后端会清 completedAt 并删投影
- 已完成行：保留现成 .done 删除线灰字，右侧「约 N 分钟」旁补小字「补记于 MM-DD HH:mm」(t.completedAt)
- 已完成任务【不显示删除按钮】；改名/改时长允许（走增量接口，后端会同步投影标题）
- 进度条【不要改、不要前端自算】：继续读后端 /plans/{id}/progress，
  后端已为 MANUAL 计划加了 done/total 分支，dispensedCount 会填总任务数，
  所以「已完成 X / Y 项任务」和百分比会自然正确
- 显示「开始日期：创建日」「目标日期：deadline」，照截图1
- 隐藏：右栏「接下来」「本周计划」、底部「完整排期时间线」、三点菜单里的
  下发预览/暂停/恢复/重新排期/参数调整/滚动重排
- 保留「编辑」按钮 → 回 ManualPlanEditor（CONFIRMED 也能改）

二、DailyTaskView.vue 对 row.source === 'MANUAL_PLAN' 的任务做只读
- 勾选框置灰禁用；隐藏/禁用 onToggle、onSkip、onRestore、onDelete、编辑、拆分、顺延、缩短时长
  等所有会改状态的操作入口
- 显示为已完成的只读行，副标题标「来自手动学习计划」，可点击跳到对应计划详情
  （DailyTaskVO 里有 planId）
- 给一句提示：「这条记录请到学习计划页打卡或撤销」
- 【不要改】MANUAL / PLAN 两类来源的任何现有渲染和操作逻辑

三、验收自查（做完逐条报结果）
  1 新建 → 选手动 → 填标题+考试日 → 加 2 个阶段各 3 个任务 → 确认 → 详情页出现清单
  2 确认后检查：daily_task 表里【没有】这个计划的任何投影（不预先下发）
  3 勾一个任务、补记成 3 天前某时刻 → daily_task 出现一条 source=MANUAL_PLAN、
    status=DONE、task_date=3 天前的记录；刷新页面仍是已完成且显示补记时间
  4 首页/统计页那天的完成率上升、热力日历那天点亮；今天不新增记录
  5 任务待办页切到 3 天前能看到这条只读记录，勾选框置灰，改不动
  6 撤销打卡 → 投影逻辑删、completedAt 清空、3 天前那天的快照回滚
  7 改补记日期（3 天前 → 5 天前）→ 旧投影删、新日期建一条，两天重算，不留两条
  8 撤销后同日重新打卡 → 不报唯一键冲突、不产生第二行（复活写法生效）
  9 计划内进度条显示「已完成 X / Y 项任务」且百分比 = X/Y；改名某已打卡任务后，
    待办页那条标题同步更新
  10 确认后再编辑：改阶段名、改任务时长、加 1 个任务、删 1 个未完成任务，
     已完成任务的勾选状态和时间不丢失；试图删已完成任务 → 后端 1013
  11 走 AI 表单创建 + 对话生成两条老路径，行为与改动前完全一致（回归）
  12 首页完成率、热力日历里手动计划的记录【只出现在打卡/补记那天】，不是每天都有

不许动：StudyPlanView.vue 的列表统计逻辑、DailyTaskService 后端逻辑、
所有 AI 计划的下发/重排相关代码。做完报告改了哪些文件 + 12 条自查结果。
```

---

## 六、风险与回退

| 风险 | 说明 | 处理 |
|---|---|---|
| 唯一键复活坑 | `uk_plan_task_date` 不含 `deleted`，撤销后同日重打卡纯 INSERT 静默失败 | upsert 用 `ON DUPLICATE KEY UPDATE deleted=0`；单测第 8 例专门守 |
| 进度恒 0% / 恒 100% | `progress()` 分母是 `dispensed`，手动任务不进下发 | 后端加 MANUAL 分支按 `done/total` 算，AI 分支不动 |
| 回流污染状态 | 若复用 `source='PLAN'`，打卡回流会把 plan_task 改成 DISPENSED | 用新值 `MANUAL_PLAN`，天然隔离 |
| 暂停/重排误删投影 | 清理 SQL 都按 `source='PLAN'` 扫 | 同上；手动计划前端也不暴露这些入口 |
| 补记改历史 streak | `recalcRange` 从 fromDate 重算到今天，连带改写连续天数 | 属预期；提示别放开到任意年份，避免重算过多天 |
| 待办页绕过前端改状态 | 直调 `PUT /daily-tasks/{id}/status` 仍可改 | dev/毕设够用；prod 建议在 `DailyTaskService.changeStatus()` 开头加一道拦截（本次不列必做） |
| CONFIRMED 后无法删计划 | 老 `delete` 只允许 DRAFT/GENERATING/FAILED | 已知边界，本次不扩大范围；如需删除可后续加 `/plans/{id}/manual` 删除并级联清投影 |
| 论文口径 | 创新点是「LLM 生成 + 贪心排程对比」 | 手动清单是并列辅助功能，不写进创新点、不动对比实验代码 |
| 回退 | 改动集中在新增文件 + 少量字段/分支 | 删新增文件、回滚 5 个「只加字段/分支」改动、DDL 两列留着不影响旧逻辑 |

## 七、自检清单（交付前过一遍，《AI协作规范-接手指南.md》§9）
- [ ] 每个前端显示的数据都核到后端真实字段（`createMode`、`completedAt`、`status`、`source`、`task_date`）
- [ ] 老接口一个没改，AI 两条路径回归通过
- [ ] 归属校验走 `getOwned`，无前端传 userId
- [ ] DDL 幂等、加列顺序正确；新 Mapper 在 `@MapperScan` 白名单包内
- [ ] 权限码复用、RBAC 种子未动
- [ ] 打卡/撤销/改补记日期都在同一事务里调了 `recalcRange`，且参数日期正确
- [ ] 构建日志无 `didn't resolve`，无 `@` 别名引用
- [ ] 单测 9 例 + 前端 12 条自查全过
