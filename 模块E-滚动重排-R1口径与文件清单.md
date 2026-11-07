# 模块 E：滚动重排（Replan）R1 — 口径梳理与文件级清单

> 版本 v1.0 · 2026-11-06 · 状态：R1 产出，供确认后进入 R2
> 依据：《模块E-滚动重排-提前启动方案.md》§13（R1=口径与状态梳理→输出 API/DTO/事务文件清单）
> 核实方法：逐文件读模块 E 现有代码 + schema_module_c/d/e，对照方案 §5/§6/§8 逐条核对

## 1. R1 目标

按方案 §13，R1 不写业务代码，只做两件事：
1. **口径与状态梳理**：把方案里的概念（SKIPPED、PLAN 投影、独占兜底、归档、裁剪）与代码真实状态对齐，锁定每条口径；
2. **输出文件级改动清单**：新建哪些文件、改哪些文件、每个文件职责与方法签名草案，供用户确认后进入 R2（后端只读预览）。

## 2. 现状核实结论（对照方案逐条）

### 2.1 独占兜底（方案 §6 专项风险）—— 风险确认存在

`GreedyDispatcher.dispatch` 三层装填，第 3 层「空日独占」源码注释明写：

> 刻意不校验 est ≤ 基于 weeklyHours 算出的日容量：独占存在的意义正是兜住「容量低于单任务时长」的病态场景……只有 est > 绝对硬顶（默认 300min）才算真装不下。

即独占会**突破 weeklyHours 算出的日容量**，靠 `soloLimit=ceil(N×0.2)` + `soloCapMinutes`(配置 `daily-cap-minutes` 默认 300) 兜底。
现有 `dispatch(...)` 无「关闭独占」参数。方案 §6 要求「重排关闭独占兜底；若必须保留则单独标出超容量日要求用户显式确认」——**风险成立，需加重载**。

### 2.2 状态枚举 —— 方案描述全部吻合

| 枚举来源 | 值 | 与方案对照 |
|---|---|---|
| `PlanTask.status` | PENDING/DISPENSED/DONE/DELAYED/CUT/ARCHIVED | §5 待重排项(DONE/PENDING/DELAYED)、裁剪项(CUT)、归档(ARCHIVED) 全部命中 |
| `DailyTask.status` | TODO/DONE/**SKIPPED** | §5「用户跳过项由 daily_task.status=SKIPPED 识别」字段存在 |
| `StudyPlan.status` | GENERATING/DRAFT/CONFIRMED/PAUSED/COMPLETED/FAILED | §2「PAUSED 不允许直接重排」与状态机一致 |
| `PlanStateMachine` | 仅 CONFIRMED→PAUSED/COMPLETED、PAUSED→CONFIRMED/COMPLETED | replan 不改 study_plan 状态，CONFIRMED 保持，无需扩状态机 |

### 2.3 版本字段 —— 已就绪

- `study_plan.current_version` INT DEFAULT 1（重排确认后 +1）
- `plan_task.version` / `plan_phase.version` INT（版本隔离）
- `replan_log` 表已建（schema_module_d），但**无 Java 实体/Mapper**（零基础）
- `replan_log` 现有字段：plan_id/from_version/to_version/window_days/completion_rate/delayed_count/actual_daily_minutes/cut_task_ids(JSON)/advice/created_at —— **缺 request_id、snapshot_hash**（方案 §11 要加）

### 2.4 归档 vs 物理删 —— 关键差异

`PlanTreeService.replaceTree` 用 `deleteBatchIds` **物理删除** plan_task/plan_phase（两表均无 `@TableLogic`）。
方案 §8 step 3 要求「旧版本 plan_task 标记 ARCHIVED，旧 plan_phase 和每日清单行保留，不物理删除」——**重排不能复用 replaceTree，需自写归档 UPDATE**。

### 2.5 投影写入/删除链路 —— 现有方法可复用一部分

`DailyTaskUpsertMapper` 现有：
- `upsertPlanTask`（INSERT…ON DUPLICATE KEY，强制 status='TODO'/source='PLAN'）—— 新版本非 DONE 任务投影写入可复用
- `logicalDeleteById(id)` —— 单条删除
- `selectPlanProjectionsFrom(planId, fromDate)` —— 按 planId+date 查，**不带 version 过滤**
- `revive(planTaskId, taskDate)` —— 只复活 deleted=1 的行
- `selectActiveUsage(planId, version, fromDate)` —— 已占用容量统计（带 version）

**缺口**：方案 §8 step 5「逻辑删除旧版本未来 TODO 的 PLAN 投影」需要按 version + task_date>today + status='TODO' 过滤，daily_task 无 version 列，要 JOIN plan_task。**需新写方法**。

### 2.6 候选集加载 —— 现有逻辑不适用

`DispatchService.loadCandidates` 只取 `STATUS_PENDING`。
方案 §5 待重排项 = PENDING + DELAYED + (DISPENSED 且 dispensed_date<today) + (DISPENSED/DISPENSED 且 dispensed_date>today 未完成) − DONE − 关联 daily_task.status=SKIPPED 的。**需新写候选集加载，JOIN daily_task 排除 SKIPPED**。

### 2.7 裁剪算法 —— 现有 dispatcher 不支持

`GreedyDispatcher` 只把装不进的放 `delayed`，不按优先级裁剪。
方案 §6 step 5「先裁优先级 3，再裁优先级 2，逐项重算；优先级 1 不裁，装不下标 DELAYED」——**需在 ReplanService 里实现裁剪编排**（多次调 dispatcher 或自写裁剪循环），不改 dispatcher 核心算法。

### 2.8 统计摘要数据源 —— time_block 需新写聚合

- `TimeBlockMapper` 仅继承 BaseMapper，无窗口聚合方法
- `Category.isStudy` Integer 字段存在（1=学习类）
- 方案 §4「实际学习分钟 = 窗口内 time_block.deleted=0 且所属 category.is_study=1 的分钟合计」——**需新写 JOIN category 的窗口聚合 SQL**

### 2.9 参数草案（方案 §9 末）—— 本期不做

方案：「若 deadline/weeklyHours 改动来自本次重排，推荐把参数草案带进 preview，confirm 同事务更新……若本期暂不支持修改参数，则删除该能力。」
现有 `PUT /api/plans/{id}/params`（updateParams）只写主表不重排，已验证可用。
**锁定：本期 replan 不带参数草案**，沿用现有 params 入口两步走（先改参数再 replan preview）。避免一次塞太多，且不破坏已验证的 params 链路。

## 3. 口径锁定决策（9 条）

| # | 口径 | 锁定结论 |
|---|---|---|
| D1 | 独占兜底 | 重排**关闭独占**：给 `GreedyDispatcher.dispatch` 加 `allowSolo` 重载，replan 传 false。现有 4 处调用不受影响（用旧重载默认 true） |
| D2 | 裁剪编排 | 在 `ReplanService` 实现裁剪循环：全量 dispatch → 若有 delayed 且含 P3，移除 P3 重算 → 仍有 delayed 且含 P2，移除 P2 重算 → 剩余 delayed 全 P1，标 DELAYED 显著提示。裁剪是建议，仅出现在预览，确认前不落库 |
| D3 | 候选集 | PENDING+DELAYED+(DISPENSED 且 dispensed_date≠今天) − DONE − (daily_task.status=SKIPPED 关联)。**当天 DISPENSED 不入候选**（当天固定不动） |
| D4 | 归档范围 | 旧版本所有 `status NOT IN ('ARCHIVED')` 的 plan_task 全标 ARCHIVED（含 DONE/PENDING/DISPENSED/DELAYED/CUT）。旧 plan_phase 保留不删 |
| D5 | 新版本阶段 | 从旧版本 plan_phase **复制**（seq/name/goal 不变，version=新）。确定性重排不重新生成阶段 |
| D6 | 新版本任务 | DONE 任务复制为新行（version=新, status=DONE, dispensed_date=原值）；非 DONE 按新排期（status=DISPENSED/DELAYED/CUT）。CUT 仅存 replan_log.cut_task_ids，不插新版本任务 |
| D7 | 投影替换 | 逻辑删除旧版本未来 TODO 投影（JOIN plan_task version=旧, task_date>today, status='TODO', source='PLAN'）；插入新版本非 DONE 任务投影（upsertPlanTask）。**DONE 投影、当天与过去投影、SKIPPED 投影均不动**。新版本 DONE 任务不写投影 |
| D8 | snapshot hash | SHA-256 over「候选任务 id 集（升序）+ 排期结果(taskId→date) + 裁剪 id 集」。confirm 时 FOR UPDATE 锁 study_plan 行后重算比对，不一致返回 409 业务码 |
| D9 | requestId 幂等 | replan_log 加 request_id VARCHAR(64) NOT NULL + snapshot_hash CHAR(64) + uk(plan_id, request_id)。confirm 先查 request_id 是否已存在，存在则返回已提交结果。历史行 request_id 允许 NULL（迁移时填占位或留 NULL，新行必填） |

## 4. 文件级改动清单

### 4.1 新建文件（纯新增，进 `com.timeplanner.plan.replan` 包）

| 文件 | 职责 | 关键内容草案 |
|---|---|---|
| `replan/entity/ReplanLog.java` | replan_log 实体 | `@TableName("replan_log")`；字段对齐表 + 新增 `requestId`/`snapshotHash`；advice 字段保留（本期存空串或建议文本） |
| `replan/mapper/ReplanLogMapper.java` | 留档读写 | extends BaseMapper；自定义 `selectByPlanIdRequestId(planId, requestId)`（幂等查）、`selectTimelineByPlanId(planId)`（versions 接口用，按 created_at 升序） |
| `replan/mapper/ReplanStatsMapper.java` | 14 天窗口统计 | `@Select` 注解 SQL：① plan_task 窗口内到期/完成/延期计数（按 version）；② time_block JOIN category(is_study=1) 窗口内按日聚合分钟 + 记录天数 |
| `replan/dto/ReplanPreviewVO.java` | 预览响应 | baseVersion, snapshotHash, stats(ReplanStatsVO), candidateSummary, placements(List), cuttable(List, P2/P3), delayed(List, P1), diff(保留原日/移动/重新加入/裁剪/延期/已完成/已跳过 计数), overCapacityDays, warning |
| `replan/dto/ReplanStatsVO.java` | 14 天摘要 | windowStart, windowEnd, sampleDays(实际有记录的自然日数), dueCount, doneCount, completionRate, delayedCount, actualDailyMinutes, recordDays |
| `replan/dto/ReplanConfirmRequest.java` | 确认请求 | `@NotBlank requestId`(UUID 由前端生成), `baseVersion`, `@NotBlank snapshotHash`, `cutTaskIds`(List<Long>, 可空，必须是预览返回的 cuttable 子集) |
| `replan/dto/ReplanResultVO.java` | 确认响应 | newVersion, fromVersion, keptDoneCount, dispensedCount, cutCount, delayedCount, summary(简版) |
| `replan/dto/ReplanVersionVO.java` | versions 列表项 | version, createdAt(该版本最早 plan_task.created_at 或 replan_log.created_at), taskCount, doneCount, isCurrent, replanLog(可空：from/to/window/rate) |
| `replan/service/ReplanService.java` | 核心编排 | 见下方方法清单 |

**ReplanService 方法清单（草案）：**
```
// 只读预览：统计摘要 + 候选集 + 禁独占排程 + 裁剪编排 + diff + hash
ReplanPreviewVO preview(Long userId, Long planId)

// 原子确认：FOR UPDATE 锁 → 重算 hash 比对 → 归档旧版本 → 插新版本阶段/任务 → 投影替换 → 版本+1 → replan_log
@Transactional
ReplanResultVO confirm(Long userId, Long planId, ReplanConfirmRequest req)

// 版本时间线
List<ReplanVersionVO> versions(Long userId, Long planId)

// 私有：候选集加载（JOIN daily_task 排除 SKIPPED，排除当天 DISPENSED）
List<GreedyDispatcher.Candidate> loadReplanCandidates(StudyPlan plan)

// 私有：裁剪编排（多次调 dispatcher.dispatch(allowSolo=false)）
GreedyDispatcher.Outcome dispatchWithCut(List<Candidate> candidates, capFn, budgetFn, from, deadline)

// 私有：snapshot hash
String snapshotHash(List<Candidate> candidates, List<Placement> placements, Set<Long> cutIds)
```

### 4.2 修改文件（接入点 + 算法扩展，均在创新盘/白名单内）

| 文件 | 改动 | 影响 |
|---|---|---|
| `plan/dispatch/GreedyDispatcher.java` | 加 `dispatch(candidates, capFn, budgetFn, from, deadline, initialUsed, boolean allowSolo)` 重载；allowSolo=false 时跳过第 3 层独占分支。旧 `dispatch(...)` 重载内部转调并传 true | 创新盘代码，现有 4 处调用零改动 |
| `plan/dispatch/DailyTaskUpsertMapper.java` | 加 `logicalDeleteFutureTodoProjections(@Param planId, @Param version, @Param today)`：UPDATE daily_task SET deleted=1 WHERE plan_task_id IN (SELECT id FROM plan_task WHERE plan_id=? AND version=?) AND task_date>? AND status='TODO' AND source='PLAN' AND deleted=0 | 新增方法，不改现有 |
| `plan/mapper/PlanTaskMapper.java` | 加 `archiveByVersion(@Param planId, @Param version)`：UPDATE plan_task SET status='ARCHIVED' WHERE plan_id=? AND version=? AND status<>'ARCHIVED'；加 `loadReplanCandidates` 查询（JOIN daily_task 排除 SKIPPED）或用 QueryWrapper 在 Service 层组装 | 新增方法，不改现有 |
| `plan/controller/StudyPlanController.java` | 加 3 接口：`POST /{id}/replan/preview`(plan:edit)、`POST /{id}/replan/confirm`(plan:edit)、`GET /{id}/versions`(plan:view) | 接入点白名单 |
| `plan/service/StudyPlanService.java` | 加 `replanPreview/replanConfirm/versions` 三个委托方法，归属校验后委托 ReplanService | 接入点，复用 getOwned |
| `src/main/resources/db/schema_module_e.sql` 或新建 `schema_replan.sql` | replan_log 加 `request_id VARCHAR(64)`、`snapshot_hash CHAR(64)`、唯一键 `uk_plan_request(plan_id, request_id)`；幂等迁移（历史行 request_id 填 NULL 或占位） | db/ 新增 schema，白名单 |

### 4.3 不改文件（边界保护）

- `PlanStateMachine.java`（replan 不改 study_plan 状态）
- `PlanTreeService.replaceTree`（重排不复用物理删，自写归档）
- `DispatchService.java`（redispatch 保留原语义，与 replan 并存）
- `auth/RBAC` 已验证代码（AuthController/JwtUtil/CryptoConfig/PermissionInterceptor/RbacService）
- 现有 `updateParams` 链路（本期 replan 不带参数草案）

## 5. 风险与边界提醒

1. **旧版本 DONE 投影的 plan_task_id 指向 ARCHIVED 任务**：重排后旧版本 DONE plan_task 被归档，但其 daily_task 投影（已 DONE）保留不动。若用户对旧版本 DONE 投影做状态变更（如取消完成），`updateStatusByDailyTask` 会把 ARCHIVED 任务改回 DISPENSEED——这是既有打卡回流链路的边界，非重排引入，但 R2 联调时要覆盖一条用例确认行为，必要时在前端对已归档版本的 DONE 投影设只读。
2. **新版本 DONE 任务无 daily_task 投影**：方案 §8 step 6 明确只写非 DONE。每日清单历史回看不到新版本的 DONE 行，但旧版本那条 DONE 投影仍在（指向旧 plan_task_id）。统计按 plan_task(version=新)，不依赖 daily_task。合理但需在验收场景 §12.3 显式覆盖。
3. **独占关闭后排程失败率上升**：weeklyHours 极低（如 3h，cap≈25min）且任务最短 30min 的病态场景，禁独占后会全部 DELAYED。方案 §6 接受此退化（优先级 1 标 DELAYED 显著提示）。R2 预览要明确提示「提高每周投入或延长截止日」。
4. **requestId 迁移**：历史 replan_log 行无 request_id，加 NOT NULL 列需先填占位值（如 `migrate_<id>`）再加 NOT NULL 约束，或本期列设为 NULLABLE、新行必填、后续再收紧。建议后者（幂等迁移友好）。
5. **FOR UPDATE 锁范围**：confirm 锁 study_plan 行，但归档/投影替换涉及 plan_task/daily_task 多行。MySQL 行锁 + 事务隔离足够，但高并发下若同一用户两个终端同时 confirm 不同 requestId，第二个会等第一个提交后再拿锁，重算 hash 不一致返回 409。符合方案 §8「至多一个成功」。

## 6. DDL 增量（幂等迁移）

```sql
-- schema_replan.sql（新建，可重复执行）
USE time_planner;

-- replan_log 加 request_id / snapshot_hash（历史行允许 NULL，新行必填）
SET @col_req := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema='time_planner' AND table_name='replan_log' AND column_name='request_id');
SET @ddl_req := IF(@col_req=0,
  'ALTER TABLE replan_log ADD COLUMN request_id VARCHAR(64) NULL COMMENT ''幂等请求ID（UUID）'' AFTER plan_id',
  'SELECT ''request_id exists'' AS msg');
PREPARE s1 FROM @ddl_req; EXECUTE s1; DEALLOCATE PREPARE s1;

SET @col_hash := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema='time_planner' AND table_name='replan_log' AND column_name='snapshot_hash');
SET @ddl_hash := IF(@col_hash=0,
  'ALTER TABLE replan_log ADD COLUMN snapshot_hash CHAR(64) NULL COMMENT ''确认依据快照hash'' AFTER request_id',
  'SELECT ''snapshot_hash exists'' AS msg');
PREPARE s2 FROM @ddl_hash; EXECUTE s2; DEALLOCATE PREPARE s2;

-- 唯一键（plan_id, request_id）；request_id 为 NULL 的历史行不受唯一键约束（MySQL 允许多个 NULL）
SET @uk := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema='time_planner' AND table_name='replan_log' AND index_name='uk_plan_request');
SET @ddl_uk := IF(@uk=0,
  'ALTER TABLE replan_log ADD UNIQUE KEY uk_plan_request (plan_id, request_id)',
  'SELECT ''uk_plan_request exists'' AS msg');
PREPARE s3 FROM @ddl_uk; EXECUTE s3; DEALLOCATE PREPARE s3;
```

## 7. 下一步（R2 范围与预估）

**R2 = 后端只读预览**（方案 §13.2）：
- 实现 `ReplanService.preview` + `ReplanStatsMapper` + `loadReplanCandidates` + `dispatchWithCut` + `snapshotHash`
- 实现 `GreedyDispatcher.dispatch(allowSolo)` 重载
- 实现 Controller/Service 三个接口的 preview 与 versions（confirm 留 R3）
- 单测：候选集加载、禁独占排程、裁剪编排、hash 稳定性、统计聚合口径
- 不写任何业务数据（preview 只读）

**预估**：R2 约 1.5 人天（9 个新文件 + 2 个修改 + 单测）。
**R3**（原子确认与审计）约 1 人天，**R4**（前端）约 1.5 人天，**R5**（联调验收）0.5 人天。合计约 4.5 人天，与方案 §13 拆分一致。

---

**请确认以下三点后进入 R2：**
1. 9 条口径决策（§3）是否全部认可，尤其 D1 独占关闭、D9 requestId 列 NULLABLE；
2. 文件清单（§4）是否在白名单边界内，有无遗漏或越界；
3. 本期不做参数草案（D9/§2.9）是否同意。

## 8. R3 补充实现口径（2026-11-06）

- `POST /{id}/replan/confirm` 携带 `requestId/baseVersion/snapshotHash/cutTaskIds`；在计划行 `FOR UPDATE` 后先查相同 requestId 的已提交日志（幂等重试），再校验 baseVersion 并重算预览 hash。hash 或版本不符返回 HTTP 409。
- 确认事务顺序：归档旧版本任务 → 复制阶段及新版本任务 → 逻辑删除旧版本未来 TODO 投影并写入新投影 → 条件推进 `current_version` → 写 `replan_log`。全程单事务，失败回滚。
- 计划行锁不阻止每日清单状态回流，因此确认事务在 hash 前按 `daily_task → plan_task` 的现有回写顺序锁定当前版本活动投影，并用 READ COMMITTED 读取锁后的状态；状态更新改为 `deleted=0` 条件更新，避免旧实体在重排逻辑删除后复活投影。
- 为保证后续版本归档后重复 requestId 仍能返回原响应，`replan_log` 增加 `result_done_count/result_dispensed_count/result_delayed_count`，保存提交时的结果计数；`cut_task_ids` 保存手动和算法裁剪 ID 并集。
- 业务码：1014 表示裁剪列表无效/含重复 ID；1015 表示当前无可重排任务。HTTP 409 仅用于请求冲突，继续用统一 `Result` 响应体。
- R3 不包含 HTTP 冒烟和前端预览抽屉；两项留给 R4 联调。
