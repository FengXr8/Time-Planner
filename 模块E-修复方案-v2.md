# 模块 E 修复方案 v2（合并二轮审查 + 上一轮遗留）

- 版本：v2.0（2026-11-01）
- 替代：`模块E-修复方案.md`（v1，仅覆盖上一轮遗留）
- 范围：模块 E「计划拆分与调度」——下发、暂停/恢复、进度、预览
- 依据：二轮只读审查结论 + 代码复核结果

---

## 0. 先校正现状（避免重复实现）

二轮审查报告中标记为「未修」的 **P0-A / P0-B 已在本轮实现并通过验证**，只是尚未提交：

| 项 | 实现要点 | 验证 |
|---|---|---|
| P0-A 暂停吞掉提前完成的未来任务 | `DispatchService.pause` 遍历投影时跳过 `status='DONE'`，保留 `daily_task` 行与统计数据；日志区分删除/保留条数 | 单测：3 条投影（2 TODO + 1 DONE），断言 DONE 不删、不回 PENDING；全量 81 条通过 |
| P0-B 恢复时复习落过去日期 | `reviveReviewProjections(planId, today)`：`task_date` 与 `plan_task.dispensed_date` 同时 `GREATEST(原值, today)` 顺延 | 真实库 `EXPLAIN` 通过；单测断言传参 today |

同时已完成（未提交）的还有：截止日校验统一为 `@Future`（创建/编辑一致，今天不可选），`DispatchService.preview / doDispatch` 的判定改为 `!isAfter(today)`。

**因此本方案只处理剩余问题**；P0-A/B 只作为「提交分组 A」的一部分入库，不再重复开发。

---

## 1. 剩余问题总表

| 编号 | 级别 | 问题 | 位置 | 分组 |
|---|---|---|---|---|
| R1 | P0 | `confirm` 对非 DRAFT 一律返回 `existingResult`，PAUSED/COMPLETED/FAILED/GENERATING 都拿到「已下发」假象 | `DispatchService.confirmAndDispatch` L89-96 | A |
| R2 | P1 | `progress` 与 `DispatchResult` 的复习口径不一致 | `DispatchService.progress` L140-173 / `buildResult` L468-482 | B |
| R3 | P1 | `SKIPPED` / `DELAYED` 任务没有重排或撤销出口 | `DailyTaskService.changeStatus` L104-124、`loadCandidates` L348-361 | B |
| R4 | P1 | `preview.overDeadline` 只算新知总时长，漏算复习 | `DispatchService.preview` L264-268 | B |
| R5 | P1 | resume 后新知与已复活复习日期脱钩；新复习不感知复活复习占用的容量 | `doDispatch` L288-323、`writeReviews` L399+ | B |
| R6 | P2 | `reviveReviewProjections` 无 `version = current_version` 过滤（replan 后必须补） | `DailyTaskUpsertMapper` L54-72 | C |
| R7 | P2 | 杂项：过时注释、测试笔误、死代码、重复保存、DONE 行仍可跳过 | 见 §2.7 | C |

---

## 2. 逐项修复设计

### R1（P0）confirm 状态机空转

**现状**：`confirmAndDispatch` 只要不是 DRAFT 就 `return existingResult(locked)`。CONFIRMED 走这条是幂等设计（网络重试），但 PAUSED/COMPLETED/FAILED/GENERATING 也走这条，等于把「非法操作」包装成「已下发」。

**修法**：
```java
if (StudyPlan.STATUS_CONFIRMED.equals(locked.getStatus())) {
    return existingResult(locked);          // 仅 CONFIRMED 幂等
}
stateMachine.assertCanTransit(locked.getStatus(), StudyPlan.STATUS_CONFIRMED); // 其余非法流转抛 1009
```
- `resume` / `complete` 已有各自的状态机入口，不受影响。
- DRAFT 走原有 `doDispatch`。
- 落地时同步更新 `confirmAndDispatch` 方法注释（L79-80 仍写「非 DRAFT 直接返回当前统计」，与新语义矛盾）。
- 预期对 PAUSED/COMPLETED 调 `POST /confirm` 返回 1009「当前状态不允许该操作」；FAILED/GENERATING 同样被状态机拒绝。

**验收**：单测 3 条（CONFIRMED 幂等 `isNew=false`、PAUSED 抛 1009、COMPLETED 抛 1009）。

---

### R2（P1）progress 与下发结果页口径统一

**现状**：结果页显示「新知排入数（`dispensedCount`）」与「复习生成数（`reviewCount`）」两格；抽屉的「已下发」是 `DISPENSED + DONE` 的全部任务，**含复习**。于是 1 新知 + 4 复习时，结果页 1 / 抽屉 5，用户以为丢数据。

**修法（推荐：后端拆字段，前端补说明）**：
1. `PlanProgressVO` 增加两个字段：
```java
int newDispensedCount,      // 已下发（新知 is_review=0）
int reviewDispensedCount    // 已下发（复习 is_review=1）
```
   保留 `dispensedCount = new + review` 兼容旧前端。
2. `progress` 循环内按 `is_review` 分别累加；`completionRate` 口径不变（done / dispensed）。
3. `PlanProgressCard.vue` 的「已下发」显示 `dispensedCount`，下方小字「新知 X / 复习 Y」；`totalTasks` 同样加「含复习 Y」提示。
4. 结果页不改（本来就把新知/复习分开显示），两处数字从此能对上。

**验收**：单测构造 2 新知（1 DONE、1 DISPENSED）+ 2 复习（1 DONE、1 DELAYED）→ `newDispensedCount=2`、`reviewDispensedCount=1`、`dispensedCount=3`、`completionRate=66.67`。

---

### R3（P1）SKIPPED / DELAYED 的出口

**SKIPPED 现状**：清单「跳过」→ `daily_task=SKIPPED`、`plan_task=DISPENSED`。语义上「跳过」= 本轮不做，不需要重排；缺的是**撤销入口**。

- 前端：`SKIPPED` 行显示「取消跳过」，调用已有 `changeStatus(id, 'TODO')`（后端已支持 TODO/DONE/SKIPPED 三态）。
- 前端：`DONE` 行隐藏「跳过」按钮（并入 R7，避免完成记录被改成跳过）。

**DELAYED 现状**：装不进截止日的任务置 DELAYED 后，除「暂停→恢复」外没有重排路径，用户看到「6 个任务装不进」却无法处理（参数编辑又只在 DRAFT）。

- 新增 `PUT /api/plans/{id}/params`：允许 CONFIRMED / PAUSED 计划修改 `deadline` 与 `weeklyHours`，校验与 `PlanTreeUpdateRequest` 一致（`@Future`、0.5~70）。
- 新增 `POST /api/plans/{id}/redispatch`：
  1. `DELAYED → PENDING`（新 mapper 方法 `resetDelayedToPending(planId, version)`）
  2. 复用 `doDispatch(locked, resumeMode=true, from)`，只重排 PENDING 新知，不重算已有复习
  3. 状态保持/推进为 CONFIRMED
- 前端：执行情况抽屉或列表行增加「重新排期」入口（改参数 + 触发 redispatch）。

> **已拍板（v2.1）**：允许。但「状态保持不变」存在语义矛盾——PAUSED 下 redispatch 会写入未来投影，与暂停"移除未来清单"的语义冲突。改为 **redispatch 对 PAUSED 隐含恢复**：状态推进 PAUSED → CONFIRMED，内部走 resume 同款流程（复活复习 → 统计占用 → 重排）；CONFIRMED 调用则状态不变。`PUT /params` 在 CONFIRMED/PAUSED 均可单独调用，不触发重排。前端按钮文案用「调整并恢复」。
> 实现注意：`doDispatch` 的空候选分支会 `advanceStatus(CONFIRMED)`，对 PAUSED redispatch 正好是目标状态，无需特判。

**验收**：单测——DELAYED 任务在延长截止日后被 redispatch 排入；API 冒烟——改 `weeklyHours=2 → 10` 后重排，延期数下降。

---

### R4（P1）preview.overDeadline 漏算复习

**现状**：`totalEst` 只累加 `outcome.placements()`，复习时长不计入，导致「装得下」误判。

**修法**（⚠️ v2.1 勘误：必须遍历 `candidates` 而非 `outcome.placements()`——**DELAYED 任务正是"装不下"的证据，用 placements 会把延期任务排除在外，overDeadline 几乎永远为 false**，反而制造回归）：
```java
int totalEst = 0;
for (GreedyDispatcher.Candidate c : candidates) totalEst += estOf(c.task()); // 含 DELAYED
for (ReviewGenerator.ReviewTask r : reviews) totalEst += r.estMinutes();
boolean overDeadline = totalEst > totalCap;
```
注意 `reviews` 在 `totalCap` 计算之后生成，需把 `totalEst` 求和挪到 `reviews` 之后（`candidates` 早已就绪）。

**验收**：单测——课程时长恰好等于 cap 时，加复习后 `overDeadline=true`。

---

### R5（P1）resume 后复习与新知脱钩 + 容量盲区

**现状**：`resume` 先 `doDispatch`（重排 PENDING 新知并生成新复习），再 `reviveReviewProjections`（复活旧复习）。旧复习按原日期（顺延到今天），新知识可能被排到更晚；`writeReviews` 的 `newUsed` 只含本轮新知，不看复活复习 → 复习可能早于学习、且同日超载。

**修法（按顺序调整）**：
1. `resume` 顺序改为：`reviveReviewProjections` → 统计复活占用 → `doDispatch`。
2. 新增 `DailyTaskUpsertMapper.selectActiveReviewUsage(planId, from)`：返回复习日投影 est 合计。注意 MyBatis 注解 SQL 不直接映射 `Map<LocalDate, Integer>`，mapper 返回 `List<DayUsage>`（date + minutes 行记录），service 内转 Map。
3. `doDispatch` / `writeReviews` 增加参数 `baseUsage`，`newUsed` 初始化为 `baseUsage` 再叠加本轮新知。
4. 日期对齐：复活后对 `is_review=1` 的任务**按轮次**校正——第 1 轮 `≥ max(原日期, today, 源任务 dispensed_date + 1)`，第 i 轮 `≥ max(原日期, today, 第 i-1 轮日期 + 1)`（同源多轮递增传播），同步投影 `task_date`；避免「复习早于源任务」以及**同源多轮撞同一天**（现有 `GREATEST(..., today)` 顺延的必然副作用：源任务后移后 D+2/D+4/D+8 三轮可能全落在同一天）。校正必须发生在第 2 步统计占用**之前**。
5. 若校正后越过截止日，则按 `ReviewGenerator` 既有策略丢弃该轮（状态置 DELAYED 或删除投影，二选一，推荐删除并记日志）。
6. 撞日守卫：复活复习之间、复活复习与新知/新复习同日总时长超 `cap × 1.2` 时按 `review-shift-max-days` 顺延（复用既有策略），并记录间隔偏移量日志（论文可量化"保序最小后移"的牺牲程度）。

> 风险：第 4 步会改变原有艾宾浩斯间隔（复习整体后移），需你确认接受「保序优先于保间隔」。

**验收**：单测——暂停 3 天后恢复，旧复习日期 ≥ 源任务新日期 + 1；同一天新旧复习总时长不超过 `cap × 1.2`。

---

### R6（P2）revive 增加版本过滤

`reviveReviewProjections` 补 `JOIN study_plan sp ON sp.id = p.plan_id AND p.version = sp.current_version`，避免 replan 后误复活旧版本复习投影。

**验收**：真实库构造两版复习投影，恢复后仅当前版本被复活。

---

### R7（P2）杂项清理

| 项 | 位置 | 处理 |
|---|---|---|
| 注释仍写「当前为 NoOp（模块 E 接入后替换）」 | `DailyTaskDispatchJob` | 改为实际实现描述 |
| 测试标题 `max(30,⌊60×25%⌋)` 应为 `min` | `ReviewGeneratorTest` L39 | 改标题 |
| `DispatchResult` 的 `preview` prop 从未传入 | `StudyPlanView.vue` | 二选一：绑 `:preview` 显示热力条，或删掉该块死代码（推荐删除） |
| `doConfirm` 在 `openPreview` 已保存后又 `updatePlanTree` | `PlanPreviewStep.vue` | 传 `skipSave` 或复用已保存的 payload |
| DONE 行仍显示「跳过」 | `DailyTaskView.vue` | `v-if="row.status !== 'DONE'"` |
| deadline=今天 + 默认明天 → 全部 DELAYED 计划仍 CONFIRMED | 后端 | 已由本轮 `@Future` 修复，无需再动 |

---

## 3. 提交分组

| 分组 | 内容 | 文件 |
|---|---|---|
| **A（P0）** | R1 + 本轮已完成的 P0-A/P0-B + 截止日口径 | `DispatchService.java`、`DailyTaskUpsertMapper.java`、`PlanTreeUpdateRequest.java`、`PlanPreviewStep.vue`、2 个测试类 |
| **B（P1）** | R2 口径、R4 overDeadline、R3 参数编辑 + redispatch、R5 resume 顺序/容量 | 后端 VO/Mapper/Service/Controller；前端 `PlanProgressCard.vue`、`StudyPlanView.vue`、`DailyTaskView.vue`、`api/plan.js` |
| **C（P2）** | R6 版本过滤 + R7 杂项 | 零散 |

允许 A 先合入（当前工作区已具备除 R1 外的全部内容）。

---

## 4. 验证清单

1. `mvn -B test`：全量（当前 81 条）→ 目标 90 条左右，0 失败
2. `npm run build`
3. `node --test src/utils/taskTimeRecord.test.js`
4. API 冒烟（`2027考研英语一`，weeklyHours=2）：
   - `POST /confirm` 对 PAUSED / COMPLETED → 1009
   - `GET /progress` 含 `newDispensedCount` / `reviewDispensedCount`
   - `PUT /params` 改 deadline → `POST /redispatch` 后 delayedCount 下降
   - `GET /dispatch-preview` 的 `overDeadline` 在含复习时为 true
5. DB 校验（R6）：两版本复习投影，恢复后旧版本仍 `deleted=1`

---

## 5. 决策记录（2026-11-01 已拍板，v2.1）

1. **R3**：PAUSED 允许改参数并重排，但 redispatch **隐含恢复**（PAUSED → CONFIRMED），不采用「状态保持不变」——理由与实现注意见 §2.3。
2. **R5**：接受「保序优先于保间隔」。因果性（先学后复习）是硬约束，间隔本是 Cepeda 10%~20% 区间内的软目标；论文口径写「理想间隔 + 保序最小后移（order-preserving minimal shift）」。实现须带 §2.5 两条守卫（同源轮次递增、撞日过 cap×1.2 顺延），并记录间隔偏移日志。
3. **R2**：抽屉「已下发」用**合计 + 小字拆分**（「新知 X / 复习 Y」）。理由：与 `completionRate`（全量 done/dispensed）同口径，只显示新知会与完成率再次失配；结果页按动作产出拆分（新知排入 / 复习生成）口径不同是合理的，两页数字可通过「抽屉合计 = 结果页新知 + 复习」互验。

**勘误汇总（v2.1）**：R4 代码片段改为遍历 `candidates`（原写法排除 DELAYED 会使 overDeadline 失真）；R5 第 2 步补 MyBatis Map 映射坑、第 4 步补轮次间递增守卫；R1 补注释同步项。
