# 模块 E「计划拆分与调度」实现方案（v2.1 合并定稿）

> 版本 v2.1 · 2026-10-31 · 状态：**已定稿，按 E1→E5 分阶段执行**（2026-11-04 更新：见下方移除说明）
> 对应需求：模块 E「计划拆分与调度」（阶段→周→日拆解、均摊下发、幂等、计划状态机）
> 上游依赖：模块 D 已交付（DRAFT 为止），交接文档 §9
> 下游预留：FR-E3 滚动重规划不在本模块范围
> v2.1 = v2.0 + 对另一版 E1 方案的逐项对照合并（采纳 5 项、保留 4 项、砍 1 项）
>
> **⚠️ 2026-11-03 复习生成移除说明**：艾宾浩斯复习生成已整体删除（ReviewGenerator / ReviewIntervalPolicy 及单测、`review-cap-ratio` / `review-shift-max-days` 配置键），存量数据 2026-11-04 已清理。`plan_task` 三列保留为遗留兼容列。本文档复习相关内容仅作历史设计存档，创新点收敛为"贪心排程 + 提示词对比实验"。

**已确认决策总表**

| # | 项 | 决策 |
|---|---|---|
| 1 | 日容量来源 | **`CapacityProvider` 链，本期只实现 `WeeklyHours`**；画像/执行数据为预留扩展点（不建 `UserProfile` 实体、不做画像页） |
| 2 | 计划状态机 | **confirm + pause + resume + complete 四个操作全做** |
| 3 | 周级实体 | **不建 `plan_week` 表**，周做 `DispatchPreviewVO` 的派生分组 |
| 4 | 负荷预检 | **提供 `GET /dispatch-preview`（只算不写）** + 前端 `LoadHeatBar` |
| 5 | 前端范围 | **完整**：DispatchResult + LoadHeatBar + PlanManageStep + 列表状态操作 + `DailyTaskView?date=` |
| 6 | 00:30 定时补发 | **本期接真实实现**（替换 NoOp）；定位 = **幂等补齐当日投影**，不做滚动续排 |
| 7 | FR-E3 LLM 建议层 | **确定性重排优先，LLM 建议默认关**；开关走 `prompt_template.is_active`（本期不写代码） |
| 8 | 空日超预算独占 | **采纳**：当天完全空 && `est ≤ daily-cap-minutes(300)` && 独占次数未超上限 → 独占一天 |
| 9 | 独占次数上限 | **`⌈任务数 × 0.2⌉`** |
| 10 | 暂停语义 | **逻辑删除**明天及以后 PLAN 投影（`deleted=1`），resume 显式复活 |
| 11 | `versions` 接口 | **砍掉**（本期只有 v1，为未来留接口违反"不为未验证需求预设计"红线） |
| 12 | `progress` 接口 | **采纳**（本期有真实数据，模块 F 前置） |
| 16 | 幂等 | **三层**：状态校验静默返回 + `ON DUPLICATE` + `selectByIdForUpdate` 悲观锁 |
| 17 | 打卡回流 | DONE→DONE；TODO/SKIPPED→DISPENSED；DELAYED/CUT **不回流** |
| 18 | 排程粒度 | **确认时一次性排到 deadline**，不做"只排未来 N 天 + 每日续排" |
| 19 | 新增表 | **无**，只补一个 `idx_plan_ver_status` 索引（幂等脚本） |
| 20 | 错误码 | 新增 1010 空树 / 1011 容量无法确定 / 1012 截止日已过 |

**v2.1 相对 v2.0 的合并内容**

| 项 | 来源 | 处理 |
|---|---|---|
| 空日超预算独占保护 | 另一版 E1 方案 | **采纳**，补三条边界（当天空 + `est≤cap` + 次数上限 ⌈N×0.2⌉）与 `capacityWarning` 告警 |
| `ReviewIntervalPolicy` 纯函数化 | 另一版 E1 方案 | **曾采纳，2026-11-03 随复习移除删除** |
| `GET /progress` 接口 | 另一版 E1 方案 | **采纳** |
| `PlanManageStep.vue` 独立管理页 | 另一版 E1 方案 | **采纳** |
| `DailyTaskView?date=` 跳转参数 | 另一版 E1 方案 | **采纳** |
| 暂停物理删除投影 | 另一版 E1 方案 | **不采纳**（丢可追溯性），改逻辑删除 + 复活 SQL |
| `GET /versions` 接口 | 另一版 E1 方案 | **砍掉** |
| 两轮装填 | 本方案 | **保留**（独占只有一次机会，cap 轮能兜住"略超预算"的大量任务） |
| 三层幂等 / 悲观锁 | 本方案 | **保留**（并发 confirm 时另一版会重复计算） |
| `dispatch-preview` + `LoadHeatBar` | 本方案 | **保留**（确认前暴露问题，而非确认后才看到一堆 DELAYED） |

---

## 0. 先回答：这里需要 Agent 吗

**不需要，本模块 LLM 调用次数 = 0。**

判定口诀是「控制流能否用 if/else 穷举」。均摊装填是贪心循环、容量是取 min，全部可以穷举。引入 LLM 会直接破坏幂等性——**同一份计划两次下发结果可能不同**，而 `uk_plan_task_date` 的设计前提是"下发是确定性的，重复执行结果一致"。

这是刻意决策，也是答辩口径：「模型只负责学什么、学多久；日期怎么排是确定性代码」。论文里这块是"LLM 之外那 7000 行"的正面证据。

（原"唯一有'智能感'的艾宾浩斯复习是查表+算术"一句随复习移除一并删除，2026-11-03。）

---

## 1. 现状核实（2026-10-31 实测代码）

| 项 | 现状 | 出处 |
|---|---|---|
| `daily_task` 表 | **已建**，含 `uk_plan_task_date(plan_task_id, task_date)` | `schema_module_c.sql` |
| `plan_task` 表 | 已建，核心字段 `status`/`dispensed_date` 齐全；`is_review`/`review_of_task_id`/`review_round` 三列**保留为遗留兼容列**（2026-11-03 复习移除后无代码读写） | `schema_module_d.sql:45-63` |
| `DailyTaskDispatchService` | **接口已存在**，唯一实现 `NoOpDailyTaskDispatchService`（`@Primary`，返回 0） | `NoOpDailyTaskDispatchService.java` |
| `DailyTaskDispatchJob` | 00:30 定时已挂，调的就是上面接口 | `DailyTaskDispatchJob.java` |
| 计划状态机 | 六个状态常量齐全，**零流转代码** | `StudyPlan.java:29-34` |
| 确认接口 | **不存在**（Controller 只有 create/list/detail/updateTree） | `StudyPlanController.java` |
| `user_profile` | 表有 `free_slots` 字段，**全仓零 entity / 零 mapper / 零引用** | grep 实证 |
| 打卡回流 | `changeStatus` 只改 `daily_task.status`，**不回写 `plan_task`** | `DailyTaskService.java:101-113` |
| 前端 | `PlanPreviewStep` 只有保存，无确认；`StudyPlanView` 状态文案已含 CONFIRMED/PAUSED/COMPLETED 但无对应操作 | `PlanPreviewStep.vue`/`StudyPlanView.vue` |
| 前端请求超时 | axios 全局 `timeout: 15000` | `utils/request.js:8` |

**结论**：表结构与调度骨架已就位，缺「真下发 + 状态机 + 回流 + 前端」。纯新增为主，不需要改表结构（只补一个索引）。

---

## 2. 需求锚定（五要素）

| 项 | 内容 |
|---|---|
| **目标** | DRAFT 计划确认后按容量均摊到日、幂等写入 `daily_task`；打卡回流 `plan_task.status=DONE`，打通闭环 |
| **输入** | `POST /api/plans/{id}/confirm`（无 body）+ 库内四表 + 配置 |
| **输出** | `plan_task.dispensed_date`+`DISPENSED`；`daily_task` 行；`study_plan.status=CONFIRMED` |
| **成功指标** | ① V3 幂等：连续两次 confirm，`daily_task` 行数增量 0；② 装填完整性：非 DELAYED 任务 100% 有 `dispensed_date`；③ confirm P95 ≤ 2s；④ 新增单测 + 旧单测全过 |
| **约束** | 不改认证/RBAC 红线；不新增权限码（复用 `plan:view`/`plan:edit`）；无 LLM 调用；`plan_task` 是唯一数据源，`daily_task` 只是投影 |
| **风险** | 截止日太近 → 大量 DELAYED（缓解：preview 预检）；`weeklyHours` 为空 → 容量兜底值需要有明确语义 |

---

## 3. 关键设计决策

### 3.1 为什么不建 `plan_week` 表

需求写「阶段→周→日三级拆解」，但 `plan_phase` 只有阶段。不新建周表，理由：

1. 周是**派生时间概念**（起始日 + 7N 天），存表即冗余，改起始日必须级联重算；
2. 下发以「天」为最小装填单位，周只是统计视图，随时可算；
3. 多一张表 = 多一处一致性风险，答辩还要解释"为什么有三级表却只有两级用途"。

**落地**：阶段持久化 → 周在 `DispatchPreviewVO` 里按周分组（供前端展示负荷）→ 日为 `daily_task` 投影。论文如实写"阶段持久化、周为派生视图、日为投影"，比硬造表更站得住。

### 3.2 本模块 LLM 调用 = 0

见 §0。所有算法确定性可复现，可单测、可离线演示（断网兜底）。

### 3.3 下发放**同步**，不用 @Async

纯 DB 操作（≤60 新任务），单计划 P95 < 2s。异步会引入"确认后状态不明"的窗口，比生成时更没必要。

**代价**：前端 axios 全局超时 15s，最坏情况（240 任务 × 12 天窗口）仍远低于此，无需单独调超时。但为稳妥，confirm 前端调用单设 `timeout: 30000`。

### 3.4 打卡回流直接注入 `PlanTaskMapper`

`DailyTaskService` 在 `com.timeplanner.service`，`PlanTaskMapper` 在 `com.timeplanner.plan.mapper`。直接注入而非定义 Port 接口，理由：`daily_task.plan_task_id` 本来就指向 plan 包实体，MyBatis-Plus Mapper 是纯数据访问，不构成循环依赖。若日后分层要求变严，可平滑切 Port 接口。

---

## 4. 架构

```
POST /api/plans/{id}/confirm  (plan:edit)
  └→ StudyPlanService.confirm(userId, planId)
       ├ 归属校验（1006）+ 状态校验（非 DRAFT → 幂等返回当前结果）
       ├ 空树校验（无任务 → 1010）
       └→ DispatchService.confirmAndDispatch(plan)
            └ 单事务 + selectByIdForUpdate 行锁：
               ① 加载任务树（phase seq + task priority/id 排序）
               ② CapacityProvider 链 → cap(d) / budget(d)
               ③ GreedyDispatcher 两轮装填 → List<Placement>
               ④ DailyTaskUpsertMapper 幂等写库
               ⑤ 状态推进：plan_task → DISPENSED/DELAYED；study_plan → CONFIRMED
           返回 DispatchResultVO(isNew, dispensedCount, delayedCount)

GET /api/plans/{id}/dispatch-preview  (plan:view)
  └→ 同一套算法 dry-run，不写库，返回按周分组的日负荷 + 预判延系数

POST /api/plans/{id}/pause | /resume | /complete  (plan:edit)
  └→ PlanStateMachine 表驱动校验 → 状态流转

DailyTaskDispatchJob (00:30, 已有骨架)
  └→ PlanDispatchServiceImpl (替换 NoOp)
       scan: CONFIRMED 计划中 status=PENDING 且 dispensed_date ≤ today 的任务
       → 幂等补写 daily_task（前提：daily_task 已存在计划未下发 → 仅补当日）

DailyTaskService.changeStatus
  └→ 新增回流：source=PLAN && planTaskId != null → 同步 plan_task.status
```

### 组件职责表

| 组件 | 职责 | 输入 | 输出 | 失败处理 |
|---|---|---|---|---|
| `CapacityProvider`（接口） | 某日学习容量（分钟） | userId, plan, date | `int cap` | 链上全部返回 ≤0 → 抛 `BizException(1011)` |
| `WeeklyHoursCapacityProvider` | `min(⌊weeklyHours/7×60⌋, hardCap)` | 同上 | cap | weeklyHours 为空 → 返回 0 交给下一个 Provider |
| `GreedyDispatcher` | 两轮贪心装填，不拆任务 | tasks, capacity, from, deadline | `List<Placement>` | 装不下 → 该任务标记 `DELAYED` |
| `PlanStateMachine` | 状态流转合法性校验 | from, to | boolean / 抛 1009 | 非法流转抛 `BizException(1009)` |
| `DispatchService` | 事务编排 + 幂等 | plan | `DispatchResultVO` | 异常回滚，不落半成品 |
| `DailyTaskUpsertMapper` | `INSERT ... ON DUPLICATE KEY UPDATE` | daily_task 行 | affected rows | 唯一键冲突静默，其他错误抛出 |
| `PlanDispatchServiceImpl` | 00:30 补发 | date | `int count` | 单计划失败记日志继续下一个（不中断整批） |

---

## 5. 数据增量（`db/schema_module_e.sql`）

**只加一个索引，不改任何表结构。** 幂等写法用 `information_schema` 判断：

```sql
-- =====================================================
-- 模块 E：计划拆分与调度（可重复执行）
-- 只补一个索引，不改任何表结构
-- plan_task 的下发扫描条件是 (plan_id, version, status)，现有两个二级索引都无法同时覆盖三列
-- =====================================================
USE time_planner;

SET @idx_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = 'time_planner'
      AND table_name   = 'plan_task'
      AND index_name   = 'idx_plan_ver_status'
);
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `plan_task` ADD INDEX `idx_plan_ver_status` (`plan_id`, `version`, `status`)',
    'SELECT ''idx_plan_ver_status already exists'' AS msg');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
```

### 复用字段的语义（已存在，本期首次写入）

| 字段 | 本期语义 |
|---|---|
| `plan_task.dispensed_date` | 装填到的日期；`DELAYED`/`CUT` 为 NULL |
| `plan_task.status` | `PENDING`→`DISPENSED`；装不进截止日→`DELAYED`；打卡完成→`DONE`；撤销→`DISPENSED` |
| `daily_task.sort_order` | `priority×100 + phaseSeq×10`，保证当天核心任务在前、阶段顺序不乱 |

---

## 6. 配置增量（`application.yml`）

```yaml
timeplanner:
  plan:
    daily-cap-minutes: 300       # 已存在：单日负荷硬顶
    dispatch:
      start-offset-days: 1       # 从明天开始装填（0=今天，仅测试用）
      new-task-ratio: 0.8        # 新学任务占日容量比例，余下 20% 为弹性余量（原为复习预留，2026-11-03 复习移除后保留防排满）
      subject-repeat-days: 3     # 同科目间隔软约束（超标只记 log，不重排）
```

**语义说明**：
- `start-offset-days: 1` — 确认当天不可能再学满 3 小时，从明天开始装填。
- `new-task-ratio: 0.8` — `budget(d) = ⌊cap(d) × 0.8⌋`，预留 20% 弹性余量（复习移除后改为防负荷爆炸的弹性余量，原复习预算语义废弃），从机制上防负荷爆炸。
- ~~`review-cap-ratio: 1.2`~~ — **2026-11-03 随复习移除删除**，不再生效。
- `subject-repeat-days: 3` — 装填时优先选"距上次同学科任务最久"的候选，属软偏好而非硬约束（硬约束会让装填失败率上升）。

---

## 7. 核心算法

### 7.1 容量模型（CapacityProvider 链）

```java
public interface CapacityProvider {
    /** 某日的学习容量（分钟）。返回 <=0 表示本 Provider 无法给出结论，交给链上下一个 */
    int capOf(Long userId, StudyPlan plan, LocalDate date);
}
```

**本期唯一实现** `WeeklyHoursCapacityProvider`：

```
cap = min( ⌊weeklyHours × 60 / 7⌋ , daily-cap-minutes )
```

**取整必须向下**（`RoundingMode.FLOOR`）——向上取整会让装填总量超出真实容量。`weeklyHours` 为 `BigDecimal`，且 `PlanCreateRequest` 已有非空校验，但防御性判空仍保留。

**兜底链**（`@Order` 升序，取第一个 >0 的结果）：

| Order | Provider | 状态 |
|---|---|---|
| 10 | `WeeklyHoursCapacityProvider` | **本期实现** |
| 20 | `ProfileCapacityProvider`（读 `free_slots` 按星期聚合） | 预留，不写 |
| 30 | `ActualLoadCapacityProvider`（近 14 天实际投入） | 预留，FR-E3 期 |

链上全部返回 ≤0 → 抛 `BizException(1011, "无法确定每日学习容量")`。这个兜底不会触发（weeklyHours 必填），但留个明确出口比返回 0 导致装填全延期好。

### 7.2 均摊装填（两轮贪心 + 空日独占，不拆任务）

```
greedyDispatch(tasks, capacity, from, deadline):
  # 排序键：phaseSeq 升序 → priority 升序 → id 升序
  # 同 (phaseSeq, priority) 内做学科分散：优先取"距上次同学科任务最久"的
  used = {}                       # date → minutes
  cursor = from
  soloLimit = ceil(tasks.size() × 0.2)    # 独占次数上限
  soloUsed  = 0

  for t in tasks:
      # 第一轮：严格预算（budget = cap × 0.8，留 20% 弹性余量）
      if place(t, cursor, budgetFn, used) -> continue
      # 第二轮：放宽到满容量（吃掉预留的 20% 弹性余量）
      if place(t, cursor, capFn, used)    -> continue
      # 第三层兜底：空日独占（防 weeklyHours 过低时全盘 DELAYED 的病态结果）
      if soloUsed < soloLimit
         && t.est <= daily-cap-minutes(300)       # 以绝对硬顶判定"真装不下"，而非当日 cap
         && used.getOrDefault(cursor, 0) == 0     # 当天完全空
         && cursor <= deadline:
          used[cursor] += t.est
          record(t, cursor, solo=true)
          soloUsed++
          continue
      t.status = DELAYED
  return placements, soloUsed

place(t, fromCursor, limitFn, used):
  d = fromCursor
  while d <= deadline:
      if used.get(d,0) + t.est <= limitFn(d):
          used[d] += t.est
          record(t, d)
          cursor = d                    # 不回退：保持阶段递进的时间单调性
          return true
      d += 1
  return false
```

**为什么需要三层**：

| 层 | 规则 | 解决的问题 |
|---|---|---|
| 第一轮 | `Σ ≤ cap×0.8` | 留 20% 给复习，减少"复习任务无处安放" |
| 第二轮 | `Σ ≤ cap` | 兜住"略超预算"的大批任务，减少不必要的 DELAYED |
| 第三层（独占） | 当天空 && `est ≤ daily-cap-minutes(300)` && 次数未超限 | `weeklyHours` 过低时（如 3h/周 ≈ 25min/天），每个任务 ≥30min，两轮全装不下 → **全部 DELAYED、`dispensedCount=0`**，用户点了确认什么都看不到。独占让这些任务至少能一天一个排进去 |

> **实现口径（E1 已落地）**：独占条件用绝对硬顶 `est ≤ daily-cap-minutes`（默认 300），**不用当日 cap**。若用当日 cap，`weeklyHours` 过低时独占层永远不会触发，与"兜底"初衷相反；超载风险由 `soloLimit` + `capacityWarning` 兜住。

**独占为什么要设上限**：若 60 个任务全靠独占，实际排成 60 天而截止日 30 天，结果从"全部 DELAYED"变成"一半 DELAYED + 一半超载"，用户体感同样差，但问题被掩盖了。上限 `⌈N×0.2⌉` 让独占只用于兜住少量边界任务，同时通过 `capacityWarning` 把"容量不足"这个根本问题明确告诉用户。

**独占必须触发告警**：`soloUsed > 0` 时 `DispatchResultVO.capacityWarning` 置为非空字符串：
> "每日容量约 25 分钟，低于单任务时长，已有 12 个任务各占一天。建议提高每周可投入时间，或延长截止日期。"

**为什么 `cursor` 不回退**：任务按阶段排序，阶段之间应有时间递进。若允许回退填充早期空隙，第一阶段的尾巴会跑到第二阶段之后，与"基础巩固→强化→冲刺"的语义相反。

**复杂度** O(N × D)，N ≤ 60（模板已约束），D ≤ 365，可忽略。

### 7.3 艾宾浩斯复习（已于 2026-11-03 移除）

> 本节原设计：间隔策略纯函数（`gaps`：daysLeft ≥60→[1,3,7,15] / 30~59→[1,3,7] / <30→[1,3]）+ 复习生成流程（`dispensed_date + gap` 落位、`est=min(30,⌊源×0.25⌋)`、`priority=1`、超容量 1.2 倍顺延最多 2 天）及三处产品判断（保复习取向、30 分钟封顶、临考压缩）。**2026-11-03 决策整体移除**：ReviewGenerator / ReviewIntervalPolicy 及其单测删除，`review-cap-ratio` / `review-shift-max-days` 配置键从 application.yml 删除，存量数据 2026-11-04 已清理（复习任务 488 行置 ARCHIVED、活跃投影 476 行逻辑删，备份见根目录 `backup_db_before_review_cleanup_20261104.sql`）。论文中 Cepeda(2006) 相关内容移至"相关理论与展望"或删除。

---

## 8. 幂等与并发

### 8.1 三层幂等

| 层 | 机制 | 覆盖场景 |
|---|---|---|
| 接口层 | `study_plan.status != DRAFT` → 返回 `DispatchResultVO(isNew=false)`，**不报错** | 用户连点、前端重发、网络重试 |
| 数据层 | `uk_plan_task_date` 唯一键 + `INSERT ... ON DUPLICATE KEY UPDATE updated_at = updated_at` | 并发确认、定时补发与手动确认撞车 |
| 事务层 | `plan_task` 状态推进与 `daily_task` 插入同事务 | 中途异常回滚，不留半成品 |

**为什么不用 `INSERT IGNORE`**：它会吞掉字段超长、类型错误等所有异常，排障时看不到真实原因。`ON DUPLICATE KEY UPDATE` 只对唯一键冲突静默。

**为什么用空更新 `updated_at = updated_at`**：语义上明确"命中已存在行时不修改任何业务字段"，且 MySQL 会返回 `affected_rows=0`，可用来判断本次实际新增行数（用于 `DispatchResultVO.isNew` 的准确性与日志统计）。

### 8.2 并发控制

`confirm` 内对 `study_plan` 行加悲观锁：

```java
// StudyPlanMapper 新增
@Select("SELECT * FROM study_plan WHERE id = #{id} AND deleted = 0 FOR UPDATE")
StudyPlan selectByIdForUpdate(@Param("id") Long id);
```

**理由**：无锁时两个并发 confirm 都读到 DRAFT，都会走完整下发计算，靠唯一键兜住数据但浪费一次全量计算，且 `plan_task.status` 更新有竞态。

**约束**：`confirm` 必须走同一个 SqlSession 事务（`@Transactional`），不能 `@Async`——这也是 §3.3 选择同步下发的直接收益。

**锁粒度**：单行、持有 < 2s，不构成瓶颈。同一用户极少并发确认同一计划。

---

## 9. 状态机与打卡回流

### 9.1 计划状态机（`PlanStateMachine`，表驱动）

```
GENERATING → DRAFT → CONFIRMED ─┬→ PAUSED ─┐
                                 │           │
                                 ├→ COMPLETED│
                                 └←──────────┘  (resume)
```

**合法流转表**（本期实现，其余一律 1009）：

| from | to | 触发接口 |
|---|---|---|
| DRAFT | CONFIRMED | confirm（同时下发） |
| CONFIRMED | PAUSED | pause |
| PAUSED | CONFIRMED | resume |
| CONFIRMED | COMPLETED | complete |
| PAUSED | COMPLETED | complete |

`GENERATING → DRAFT/FAILED` 由 `PlanGenerateService` 直接写库（模块 D 已实现），**不经过状态机**——那条路径是异步生成的结果，不是用户触发的流转，混在一起会让状态机的单测变复杂。

**实现**：`Map<String, Set<String>> ALLOWED` 静态表 + `assertCanTransit(from, to)`。单测可穷举 6×6=36 种组合。

### 9.2 打卡回流（关键接入点改造）

现状 `DailyTaskService.changeStatus` 改完 `daily_task` 就结束，`plan_task` 永远停在 DISPENSED，完成率统计与 FR-E3 数据源全部失真。

```java
// changeStatus 内，daily_task 落库后：
if (DailyTask.SOURCE_PLAN.equals(task.getSource()) && task.getPlanTaskId() != null) {
    planTaskMapper.updateStatusByDailyTask(task.getPlanTaskId(), status);
}
```

映射规则：

| daily_task.status | plan_task.status |
|---|---|
| DONE | DONE |
| TODO（撤销打卡） | DISPENSED |
| SKIPPED | DISPENSED（跳过不算完成，但仍算已下发） |

**为什么不回写 DELAYED/CUT**：`plan_task` 的 DELAYED 是下发期决策，用户跳过某天任务不改变该决策，改它会让重排容量计算失真。

### 9.3 pause / resume 语义（逻辑删除 + 显式复活）

**已确认：用逻辑删除，不用物理删除。** 理由：`daily_task` 有 `deleted` 字段且模块 C 全程走 `@TableLogic`，物理删除会绕过项目既有约定；且暂停是用户可反向操作，误触后应可恢复。

```
pause(planId):
  事务内：
    ① 明天及以后的 source=PLAN 投影 → 逻辑删除（UPDATE ... SET deleted=1）
       ★ 只用 SQL 的 UPDATE，不能用 deleteById（MyBatis-Plus 逻辑删除会正常执行，
         但为了明确"是暂停导致的删除"而非"用户删除"，用专门的方法名）
    ② 对应的 plan_task → status=PENDING，dispensed_date=NULL
    ③ study_plan → PAUSED
    今天及过去：一行不动

resume(planId):
  事务内：
    ① study_plan → CONFIRMED
    ② 只重排剩余 PENDING 的新知任务（走与 confirm 相同的装填逻辑），写投影时用 revive 复活
    ③ 复习任务不回 PENDING、不重新生成：按 planId 批量复活其已删除投影（日期保持原样）
       UPDATE daily_task d JOIN plan_task p ON p.id=d.plan_task_id
          SET d.deleted=0, d.status='TODO'
        WHERE p.plan_id=? AND p.status='DISPENSED' AND p.is_review=1 AND d.deleted=1
```

> **实现口径（E3 已落地）**：暂停时复习任务只删投影、`plan_task.status` 保持 `DISPENSED`；恢复时若把复习任务当新知重排，会把原本排在未来的 46 条复习任务挤到次日并产生大量 DELAYED（实测 `dispensed=53, delayed=17`）。因此 `resetToPending` 带 `AND is_review = 0`，复习投影走 `reviveReviewProjections` 批量复活、日期不变。

**关键坑（必须写进实现和单测）**：

`uk_plan_task_date(plan_task_id, task_date)` 唯一键**不包含 `deleted` 列**。所以逻辑删除后重新下发同一 `(plan_task_id, task_date)` 时：

```sql
-- ❌ 错误做法：只靠 upsert，deleted 仍是 1，任务"看起来下发成功"但清单里没有
INSERT INTO daily_task (...) VALUES (...)
ON DUPLICATE KEY UPDATE updated_at = updated_at;
-- 命中已删除行 → 只更新 updated_at，deleted 仍为 1 → 静默失败

-- ✅ 正确做法：resume 时先显式复活
UPDATE daily_task
   SET deleted = 0, status = 'TODO', completed_at = NULL, updated_at = NOW()
 WHERE plan_task_id = #{planTaskId} AND task_date = #{taskDate};
```

**这条是静默失败，最难查**——接口返回 200、日志显示"下发成功"，用户打开清单却什么都没有。必须单测覆盖（T16）。

**pause 的其他边界**：
- **不补发**：00:30 定时任务跳过 PAUSED 计划；
- **不可编辑**：`updateTree` 仍限 DRAFT；
- **完成不删历史**：`complete` 只做状态流转，一行投影都不删；
- **今天的投影保留**：用户今天已经看到的任务不该凭空消失。

`resume` 后：下一次 00:30 或手动 resume 内部即完成重新下发，不依赖定时任务。

---

## 10. 接口清单

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/plans/{id}/confirm` | plan:edit | DRAFT→CONFIRMED 并下发；非 DRAFT 幂等返回 |
| GET | `/api/plans/{id}/dispatch-preview` | plan:view | 只算不写，返回负荷预览 |
| GET | `/api/plans/{id}/progress` | plan:view | 进度统计（模块 F 前置） |
| POST | `/api/plans/{id}/pause` | plan:edit | CONFIRMED→PAUSED（逻辑删除未来投影） |
| POST | `/api/plans/{id}/resume` | plan:edit | PAUSED→CONFIRMED（复活 + 重新下发） |
| POST | `/api/plans/{id}/complete` | plan:edit | CONFIRMED/PAUSED→COMPLETED |

> **`GET /versions` 已砍掉**：本期只有 v1，返回恒定数据无信息量；且为 E2 预设计的字段结构到 E2 必改（重排需要 `replan_log` 的完成率、裁剪清单、LLM 建议等）。E2 做重排时用 `SELECT DISTINCT version FROM plan_task WHERE plan_id=?` 重新设计，不预留。

**DTO 设计**

```java
// DispatchResultVO
record DispatchResultVO(
    boolean isNew,           // false = 重复确认，未产生新数据
    int dispensedCount,      // 新学任务已排入数
    int reviewCount,         // 复习任务生成数
    int delayedCount,        // 装不进截止日的任务数
    int soloCount,           // 靠"空日独占"排入的任务数
    String capacityWarning,  // 容量不足告警（soloCount>0 或 delayedCount 占比过高时非空）
    LocalDate firstDate,     // 最早排入日期
    LocalDate lastDate,      // 最晚排入日期
    List<DelayedTaskVO> delayedTasks   // 延期清单（title/subject/estMinutes）
)

// DispatchPreviewVO —— 周为派生分组
record DispatchPreviewVO(
    int capPerDay,
    int budgetPerDay,
    List<WeekLoad> weeks,        // 按 ISO 周分组
    List<DayLoad> days,          // 天级明细（热力条用）
    int predictedDelayedCount,
    int predictedSoloCount,      // 预判需要独占的任务数
    List<DelayedTaskVO> predictedDelayedTasks,
    boolean overDeadline,        // 总量 > 截止日前总容量
    String capacityWarning
)

// WeekLoad: weekIndex, startDate, endDate, totalMinutes, capMinutes, days(List<DayLoad>)
// DayLoad:  date, estMinutes, capMinutes, taskCount, loadRatio(0~1.5)

// PlanProgressVO
record PlanProgressVO(
    int totalTasks,          // plan_task 总数（当前版本，不含 ARCHIVED）
    int dispensedCount,      // DISPENSED + DONE
    int doneCount,           // DONE（打卡回流）
    int delayedCount,        // DELAYED
    int pendingCount,        // PENDING（暂停后回退的）
    BigDecimal completionRate,  // doneCount / dispensedCount（百分比，2 位小数）
    LocalDate firstDate,
    LocalDate lastDate
)
```

---

## 11. 文件级改动清单

### 纯新增 — 后端 18 文件

| 文件 | 职责 | 预估行数 |
|---|---|---|
| `plan/dispatch/CapacityProvider.java` | 容量接口 | 10 |
| `plan/dispatch/WeeklyHoursCapacityProvider.java` | 本期唯一实现 | 30 |
| `plan/dispatch/GreedyDispatcher.java` | 两轮装填 + 空日独占 | 120 |
| `plan/dispatch/PlanStateMachine.java` | 状态流转表驱动 | 40 |
| `plan/dispatch/DispatchService.java` | 事务编排 + 幂等 + 预览 | 180 |
| `plan/dispatch/PlanDispatchServiceImpl.java` | 00:30 补发（替换 NoOp） | 70 |
| `plan/dispatch/DailyTaskUpsertMapper.java` | ON DUPLICATE / 逻辑删除 / 复活 | 45 |
| `plan/dispatch/dto/DispatchResultVO.java` | 下发结果 | 45 |
| `plan/dispatch/dto/DispatchPreviewVO.java` | 预览（含 WeekLoad/DayLoad） | 85 |
| `plan/dispatch/dto/PlanProgressVO.java` | 进度统计 | 30 |
| `plan/dispatch/dto/DelayedTaskVO.java` | 延期任务项 | 20 |
| `resources/db/schema_module_e.sql` | 一个索引（幂等脚本） | 20 |
| `test/.../GreedyDispatcherTest.java` | 装填单测 7 条 | 180 |
| `test/.../PlanStateMachineTest.java` | 状态机穷举 | 80 |
| `test/.../DispatchServiceTest.java` | 幂等/暂停复活/回流单测 6 条 | 220 |

### 接入点修改 — 7 文件

| 文件 | 改动 | 预估行数 |
|---|---|---|
| `plan/controller/StudyPlanController.java` | 加 6 个端点（confirm/preview/progress/pause/resume/complete） | +55 |
| `plan/service/StudyPlanService.java` | 加 6 个方法，注入 DispatchService | +90 |
| `plan/mapper/StudyPlanMapper.java` | 加 `selectByIdForUpdate` | +6 |
| `plan/mapper/PlanTaskMapper.java` | 加 `updateStatusByDailyTask`、`resetToPending` | +14 |
| `service/DailyTaskService.java` | 注入 PlanTaskMapper + 回流逻辑 | +15 |
| `service/NoOpDailyTaskDispatchService.java` | 去掉 `@Primary`、保留 `@Service`（真实实现由 `PlanDispatchServiceImpl` 的 `@Primary` 胜出） | 3 |
| `resources/application.yml` | 加 `dispatch.*` 五项 | +7 |

### 前端 — 新增 2 + 修改 4

| 文件 | 改动 |
|---|---|
| `views/plan/DispatchResult.vue` | **新增**：下发概览（N 条排入 / M 条延期 / K 条复习）、日历概览、延期清单、去今日清单入口 |
| `views/plan/LoadHeatBar.vue` | **新增**：天级负荷色块条（黄 60% → 红 100%），支持周分组折叠 |
| `views/plan/PlanPreviewStep.vue` | 底部加"确认并下发"按钮；点击先调 preview 展示热力条，二次确认后调 confirm |
| `views/StudyPlanView.vue` | 列表操作列按状态渲染：DRAFT→编辑/确认，CONFIRMED→暂停/完成，PAUSED→恢复/完成；新增 `dispatch` 模式 |
| `api/plan.js` | 加 5 个 API 方法 |
| `views/DashboardView.vue`（可选） | 若有"今日计划任务"卡片，加来源徽标（低优先，可砍） |

### 零改动（红线）

`AuthController` / `JwtUtil` / `CryptoConfig` / `PermissionInterceptor` / `RbacService` / `LoginView.vue` / `AdminUsersView.vue` —— 全部不碰。不新增权限码。

---

## 12. 错误处理矩阵

| 场景 | 分类 | 处理 | 用户可见提示 |
|---|---|---|---|
| 计划不存在 / 非本人 | 终止 | `BizException(1006)` | "计划不存在或无权限" |
| 状态非 DRAFT 时 confirm | 幂等正常分支 | 返回 `isNew=false` + 当前统计 | 无提示（静默成功） |
| 非法状态流转（pause 一个 DRAFT） | 终止 | `BizException(1009)` | "当前状态不支持该操作" |
| 计划树为空 | 终止 | `BizException(1010)` | "计划没有任务，请先添加或重新生成" |
| 容量无法确定 | 终止 | `BizException(1011)` | "无法确定每日学习容量，请检查每周投入设置" |
| 截止日已过 | 终止 | `BizException(1012)` | "截止日期已过，请先修改截止日期" |
| 全部任务 DELAYED | 正常分支 | 事务提交，返回 `dispensedCount=0` | 结果页显著提示"当前容量下无法排入任何任务" |
| DB 异常 | 终止 | 事务回滚，抛 `RuntimeException` | 全局异常处理器 → 500 |
| 00:30 补发单计划失败 | 可恢复 | try-catch 记 error 日志，继续下一个计划 | 无（后台任务） |

---

## 13. 验证方案

### 13.1 单元测试（20 条，离线无需数据库）

| 编号 | 用例 | 断言 |
|---|---|---|
| T1 | `GreedyDispatcher` 空任务列表 | 返回空，不抛异常 |
| T2 | 全部装得下 | 每条有 `dispensedDate`，无 DELAYED |
| T3 | 严重超载 | priority=3 先变 DELAYED，priority=1 尽量保留 |
| T4 | 单任务 > 日容量 | `est > cap` → DELAYED（不独占），其他任务正常装填 |
| T5 | 两轮装填生效 | 第一轮装不下的任务，第二轮用满 cap 时装得上 |
| T6 | cursor 不回退 | 第二阶段任务日期 ≥ 第一阶段最后一个任务日期 |
| T7 | **空日独占生效** | `weeklyHours=3`（cap=25）、任务 est=30 → 独占排入，`soloCount>0` |
| T8 | **独占次数上限** | 10 个任务、cap=25、est=30 → 只有 `⌈10×0.2⌉=2` 个独占，其余 DELAYED |
| T9 | **独占触发告警** | `soloCount>0` → `capacityWarning` 非空且含"每日容量"字样 |
| T10 | 复习间隔边界 | daysLeft=59→[1,3,7]；=60→[1,3,7,15]；=29→[1,3]；=30→[1,3,7] |
| T11 | 复习时长封顶 | 源 120→30；源 60→15；源 40→10；源 10→2 |
| T12 | 复习超截止 | d+7 > deadline 时不生成该轮 |
| T13 | 复习优先级 | 生成的任务 `priority=1`、`is_review=1`、`reviewOfTaskId` 正确 |
| T14 | 状态机穷举 | 5 条合法流转通过，其余 31 种组合全抛 1009 |
| T15 | 幂等：第二次 confirm | `dispatch` 第二次调用时 `daily_task` 增量 = 0 |
| T16 | **暂停→恢复复活** | 暂停后 `deleted=1`；恢复后原行 `deleted=0` 且 `status=TODO`，**总行数不增** |
| T17 | 容量取 min | weeklyHours=10h（≈85min/天）、硬顶 300 → cap=85 |
| T18 | 容量向下取整 | weeklyHours=1h → 60/7=8.57 → floor=8，不是 9 |
| T19 | 打卡回流映射 | DONE→DONE；TODO→DISPENSED；SKIPPED→DISPENSED |
| T20 | 暂停只动明天及以后 | 今天与过去的投影 `deleted` 保持 0 |

### 13.2 验收用例（对照路线图 §12）

| 编号 | 场景 | 预期 |
|---|---|---|
| **V3** | 连续两次 confirm | `SELECT COUNT(*) FROM daily_task WHERE user_id=?` 两次相同 |
| ~~V8~~ | ~~200min 新知任务计划确认~~ | **2026-11-03 随复习移除废弃**（原预期 d+1/d+3/d+7 出现复习任务） |
| **V8b** | 截止日距确认日 20 天 | 只有 d+1/d+3 两轮 |
| **V2'** | confirm 耗时 | P95 ≤ 2s |
| **V11** | 打卡回流 | 打卡后 `plan_task.status=DONE`；撤销后回 `DISPENSED` |
| **V12** | 并发 confirm | 两线程同时确认 → 一个成功、一个 `isNew=false`，无异常无重复行 |
| **V13** | 状态机 | DRAFT 直接 pause → 1009；CONFIRMED→PAUSED→CONFIRMED 全通 |
| **V14** | 暂停/恢复 | 暂停后明天及以后投影消失（`deleted=1`）、今天不动；恢复后复活且行数不变 |
| **V15** | 容量病态场景 | `weeklyHours=3` 计划确认 → 至少部分任务排入（靠独占），且 `capacityWarning` 非空 |
| **V16** | 进度接口 | `doneCount` 与打卡数一致；`completionRate = done/dispensed` |

### 13.3 验收 SQL

```sql
-- 装填完整性：DISPENSED 必须有日期，PENDING 必须为 0
SELECT status, COUNT(*) AS cnt,
       SUM(dispensed_date IS NULL) AS missing_date
FROM plan_task WHERE plan_id = ? AND version = ?
GROUP BY status;

-- 幂等：两次 confirm 前后行数对比
SELECT COUNT(*) FROM daily_task WHERE user_id = ? AND deleted = 0;

-- 复习分布
SELECT task_date, COUNT(*) AS cnt, SUM(est_minutes) AS mins,
       GROUP_CONCAT(review_round ORDER BY review_round) AS rounds
FROM daily_task d JOIN plan_task p ON d.plan_task_id = p.id
WHERE d.user_id = ? AND p.is_review = 1
GROUP BY task_date ORDER BY task_date;

-- 每日负荷（检查是否超 cap）
SELECT task_date, SUM(est_minutes) AS mins, COUNT(*) AS tasks
FROM daily_task WHERE user_id = ? AND deleted = 0
GROUP BY task_date ORDER BY task_date;

-- 回流一致性：DONE 的 daily_task 必须对应 DONE 的 plan_task
SELECT COUNT(*) FROM daily_task d JOIN plan_task p ON d.plan_task_id = p.id
WHERE d.status = 'DONE' AND p.status <> 'DONE';
```

### 13.4 手工验收路径（答辩演示脚本，全程离线）

```
1. generator=rule 创建计划 → 等 DRAFT（2 秒内）
2. 预览页点「确认并下发」→ 先看负荷热力条（按周分组，红色天=超 100%）
3. 二次确认 → 跳下发结果页：N 条已排入 / M 条延期 / K 条复习
4. 去今日清单 → 看到明天的计划任务，来源徽标"计划"，显示科目
5. 打卡其中一条 → 回计划详情，该任务状态变"已完成"
6. 查库验证 d+1 出现复习任务（V8）
7. 列表页：计划状态"已确认"，可暂停/完成
```

**全程不需要 LLM、不需要网络**——断网兜底演示的完整链路。

---

## 14. 分阶段实施（共 6 人天）

| 阶段 | 内容 | 验收产出 | 预估 |
|---|---|---|---|
| **E1** | 容量 Provider + 三趟装填（含空日独占）+ 幂等写库 + confirm 接口 | **V3 / V15 通过，计划进明日清单** | 1.75 人天 |
| **E2** | ~~`ReviewIntervalPolicy` + 复习生成~~ | **2026-11-03 随复习移除删除**（原 V8 / V8b 验收一并废弃） |
| **E3** | 状态机（pause/resume/complete）+ 逻辑删除与复活 + 打卡回流 + progress 接口 | V11 / V13 / V14 / V16 通过 | 1 人天 |
| **E4** | 前端：LoadHeatBar + DispatchResult + PlanManageStep + 列表操作 + `DailyTaskView?date=` | 手工验收路径跑通 | 1.75 人天 |
| **E5** | 00:30 定时补发接真实实现 + dispatch-preview 接口 | 隔日补发验证 | 0.75 人天 |
| — | 单测贯穿（20 条） | 38 条总单测全过（18 旧 + 20 新） | 含在上述 |

**E1 是关键路径**：做完当天就能演示"计划进了今日清单"——这是整个系统「记录→规划→执行→调整」闭环的第一次真正贯通。后续 FR-E3 重排的数据源（`plan_task.status` 回流）也从这里开始积累。

---

## 15. 风险与下一步

### 风险清单

| # | 风险 | 概率 | 影响 | 应对 |
|---|---|---|---|---|
| R1 | 容量来源单一（只有 `weeklyHours`），"用真实时间数据规划"的产品主张弱一格 | **高** | 低 | `CapacityProvider` 扩展点已留；论文如实写"容量提供者链式设计，当前实现基于目标声明白值，画像与执行数据两类提供者为预留实现"。画像录入页列 backlog，不阻塞本模块 |
| R2 | 截止日很近 → 大量 DELAYED，用户困惑 | 中 | 中 | `dispatch-preview` 预检 + 结果页显著提示"建议延长截止日或降低每周投入" |
| R3 | E1 若不先跑通就做前端，会返工 | 中 | 中 | 严格按 E1→E2→E3→E4→E5 顺序，E1 结束先验 V3 再往下 |
| R4 | 打卡回流跨包依赖被质疑分层 | 低 | 低 | §3.4 已说明理由；可平滑切 Port 接口 |
| ~~R5~~ | ~~复习任务与手工任务挤占同日容量~~ | **2026-11-03 随复习移除废弃** |
| R6 | 悲观锁在长事务下阻塞 | 低 | 低 | 单计划 < 2s，锁持有极短；同用户极少并发确认同一计划 |
| R7 | 00:30 补发的扫描范围若写宽，会误补历史日期 | 中 | 中 | 严格限定 `dispensed_date <= today` 且 `>= today`（只补当天漏掉的），历史漏发不追补（避免用户体验突变） |

### 下一步（按优先级）

1. **确认本方案** → 我从 E1 出码（CapacityProvider + GreedyDispatcher + DispatchService + confirm 接口 + 单测）
2. E1 跑通后立即验 V3，再进 E2
3. E3 的打卡回流需要同时确认：现有 8 条 `DailyTaskService` 单测是否需同步补断言（我会加 2 条）
4. 前端 E4 期间需要你本地起前后端联调（我无法替代真实交互验证）

---

## 16. 决策确认表

### 已全部确认

| # | 项 | 决策 |
|---|---|---|
| 1 | 日容量来源 | `CapacityProvider` 链，本期只实现 `WeeklyHours` |
| 2 | FR-E3 LLM 建议层 | 确定性重排优先，LLM 建议默认关（本期不写代码，仅记设计） |
| 3 | 状态机范围 | 一并做 pause / resume / complete |
| 4 | 周级实体 | 不建表，周做派生视图 |
| 5 | dispatch-preview | 提供 + 前端 `LoadHeatBar` |
| 6 | 前端范围 | 完整（DispatchResult + LoadHeatBar + PlanManageStep + 列表操作 + `?date=`） |
| 7 | 00:30 定时补发 | 本期接真实实现，定位 = 幂等补齐当日投影 |
| 8 | 空日超预算独占 | 采纳，带上限与告警 |
| 9 | 独占次数上限 | `⌈任务数 × 0.2⌉` |
| 10 | 暂停语义 | **逻辑删除**（`deleted=1`），resume 显式复活 |
| 11 | `versions` 接口 | **砍掉** |
| 12 | `progress` 接口 | 采纳 |
| 13 | 分阶段顺序 | E1→E5，每阶段结束验收 |
| 14 | `NoOp` 处理 | 保留 `@Service`、**去掉 `@Primary`**；真实实现 `PlanDispatchServiceImpl` 标 `@Primary`（`@ConditionalOnMissingBean` 在组件扫描顺序下不可靠，不采用） |
| 15 | 新增错误码 | 1010 空树 / 1011 容量无法确定 / 1012 截止日已过 |
| 16 | `sort_order` 公式 | `priority×100 + phaseSeq×10` |

### 执行中需你配合

| 项 | 说明 |
|---|---|
| E1 后验收 | 我会给出验收 SQL 与单测命令，需你本地跑一次确认 V3 |
| E4 前端联调 | 需要你本地起前后端，真实点击验证（我无法替代交互验证） |
| 索引 EXPLAIN | 落地 `schema_module_e.sql` 前跑一次 `EXPLAIN`，确认索引必要性 |

### 待核实（3 条，不阻塞开工）

1. `[待核实: 实测]` Cepeda et al.(2006) 原文的具体数值结论 — 论文引用前须核对原文（*Psychological Bulletin* 132(3), 354–380），我不凭记忆写具体百分比。
2. `[待核实: 本地 EXPLAIN]` `plan_task` 现有两个索引能否覆盖 `(plan_id, version, status)` 扫描 — 60 任务量级影响小，但 FR-E3 版本堆积后会放大，落地前跑一次 `EXPLAIN` 决定 §5 索引是否必要。
3. `[待核实: 实测]` MyBatis-Plus 3.5.7 手写 `@Insert` 配 `ON DUPLICATE KEY UPDATE` 时，`@Options(useGeneratedKeys=true)` 的返回值行为 — 空更新时 `getGeneratedKeys` 可能不返回新 id，若影响"判断是否新插入"，改为先查后插。
