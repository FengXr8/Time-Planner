# 模块 E 滚动重排 R2：只读预览实现与单测说明

> 版本 v1.0 · 2026-11-06 · 状态：R2 完成（只读，不落业务数据）
> 依据：《模块E-滚动重排-提前启动方案.md》§4~§7、§13.2；《模块E-滚动重排-R1口径与文件清单.md》D1~D9
> 验证结果：ReplanServiceTest 13/13 通过；全量 `mvn test` 159 用例 0 失败 1 跳过（BUILD SUCCESS）

## 1. R2 范围回顾

R2 只做「看得见但改不动」的部分：用户点「滚动重排」后，服务端算出**统计摘要 + 候选集 + 新排期 + 裁剪建议 + 版本差异 + 快照指纹**并返回，全程不写 `plan_phase` / `plan_task` / `daily_task` / `replan_log`。写入与版本切换属 R3（confirm）。

## 2. 落地清单（代码现状）

### 2.1 预览主链路

| 文件 | 职责 |
|---|---|
| `replan/service/ReplanService.java` | `preview()` 编排：状态门禁 → `buildStats` → `loadReplanCandidates` → `dispatchWithCut` → `buildDiff` → `snapshotHash` |
| `replan/dto/ReplanPreviewVO.java` | baseVersion / snapshotHash / stats / candidateCount / placements / cuttable / delayed / diff / overCapacityDays / warning |
| `replan/dto/ReplanStatsVO.java` | 14 天窗口口径（sampleDays / recordDays / dueCount / doneCount / completionRate / delayedCount / actualDailyMinutes） |
| `replan/dto/ReplanVersionVO.java` | 版本时间线条目（首次确认版本 replanLog 为 null） |
| `replan/mapper/ReplanStatsMapper.java` | 两条 JOIN 聚合 SQL：`selectStudyMinutesByDate`（time_block ⋈ category.is_study=1）、`selectSkippedPlanTaskIds`（daily_task.status=SKIPPED） |
| `replan/mapper/ReplanLogMapper.java` | `selectByPlanIdRequestId`（R3 幂等用）、`selectTimelineByPlanId`（versions） |
| `dispatch/GreedyDispatcher.java` | `dispatch(..., initialUsed, allowSolo)` 重载；replan 传 `false` 跳过第 3 层空日独占 |
| `controller/StudyPlanController.java` / `service/StudyPlanService.java` | `POST /{id}/replan/preview`（plan:edit）、`GET /{id}/versions`（plan:view），归属校验复用 `getOwned` |

### 2.2 本轮新增 / 修复

| 项 | 内容 |
|---|---|
| 新增单测 | `src/test/java/com/timeplanner/plan/replan/service/ReplanServiceTest.java`（13 用例） |
| **修复启动级缺陷** | `TimePlannerApplication` 的 `@MapperScan` 未包含 `com.timeplanner.plan.replan.mapper`，导致两个重排 Mapper 未注册、`replanService` 注入失败、应用上下文启动即崩。已补该包（接入点改动，超出 R1 白名单，需知悉） |
| 执行 DDL | `db/schema_replan.sql` 已在本地库执行：`replan_log` 增加 `request_id` / `snapshot_hash` 与 `uk_plan_request(plan_id, request_id)`，幂等可重复执行 |

## 3. 关键口径的实现落点

| 口径 | 实现事实 |
|---|---|
| D1 禁独占 | `dispatchWithCut` 三次调用均显式 `allowSolo=false`。cap=25、est=30 的病态场景下任务进 `delayed` 而非被独占排入；`overCapacityDays` 因此恒为空（字段保留给未来"允许独占 + 标超容量日"的口子） |
| D2 裁剪编排 | 全量排程 → 有 `delayed` 且含 P3 则移除全部 P3 重排 → 仍有 `delayed` 且含 P2 则移除全部 P2 重排 → 剩余 `delayed` 必为 P1，只提示不裁。批量裁同优先级等价于"逐项裁到该级清空"，避免 O(n) 次重算 |
| D3 候选集 | `PENDING` / `DELAYED` / `DISPENSED 且 dispensedDate ≠ today` 入候选；`DONE` 计 doneKept 不入候选；`daily_task.status=SKIPPED` 排除并计 skipped；`CUT` / `ARCHIVED` 排除。当天 DISPENSED 固定不动 |
| 统计分母 | `dueCount=0` 时 `completionRate=null`（前端显示"暂无到期任务"），不返回 0%；`recordDays=0` 时 `actualDailyMinutes=0` 并配合文案"暂无时间记录"，容量不被当作 0 证据 |
| D8 hash | SHA-256 over `候选 id 升序 \| 排期(taskId:date) 升序 \| 裁剪 id 升序`，不含时间戳，故同快照必得同值；confirm 时 FOR UPDATE 重算比对，不一致 409 |
| 只读 | preview 的读取仅 4 处：`planTaskMapper.selectList`（统计）、`treeService.loadTree`、`selectSkippedPlanTaskIds`、`selectStudyMinutesByDate`；无 insert/update/delete，不触碰 `replaceTree` |

## 4. 单测覆盖（13 用例）

| 编号 | 用例 | 断言要点 |
|---|---|---|
| R1 | PAUSED 拒绝 | 业务码 1009，提示"先恢复" |
| R2 | 截止日 = 今天 / 已过 | 业务码 1012 |
| R3 | 候选集五条口径 | candidateCount=4（2/3/5/6）；当天与 CUT/ARCHIVED/SKIPPED 不进；doneKept=1、skipped=1、moved=2、rejoined=2 |
| R4 | 全 DONE 空候选 | 空 placements + "无可重排任务" + hash 仍为合法 64 位十六进制 + 完成率 100 |
| R5 | 禁独占 | cap=25 & est=30 → placements 空、delayed=1（P1）、warning 含"延长截止日期"（对照 GreedyDispatcherTest T7：allowSolo=true 时会被独占排入） |
| R6 | 裁剪编排 | 单日 cap=100 + 三条 60min：P1 排入、P2/P3 裁掉、delayed 空、diff.cut=2 |
| R7 | 容量充足 | placements=3、cut=0、delayed=0、warning=null |
| R7b | cuttable 口径 | 仅 P2/P3 候选进入 cuttable，P1 绝不出现 |
| R8 | 统计口径 | windowStart=今天-13、sampleDays=14、recordDays=2、dueCount=3、doneCount=1、rate=33.33、delayedCount=2（逾期与 DELAYED 去重）、actualDaily=75 |
| R8b | 无到期无记录 | rate=null、recordDays=0、actualDaily=0 |
| R9 | hash 稳定性 | 同快照两次预览 hash 相同；候选集增加一条则 hash 改变 |
| R10 | 只读性 | verify 无 plan_task insert/update/delete、无 replan_log insert、无 replaceTree；`loadTree` 恰一次 |
| R11 | versions 派生 | v1 taskCount=3/done=2/无 replanLog；v2 isCurrent=true 且关联 from=1→to=2 |

## 5. 验证方式（本机）

```powershell
# 单测
& "D:\Course\IDEA\IntelliJ IDEA 2024.1\jbr\bin\java.exe" `
  -Dmaven.home=D:\Course\apache-maven-3.9.15-bin\apache-maven-3.9.15 `
  -Dmaven.multiModuleProjectDirectory="D:\Course\毕设\time-planner" `
  -Dclassworlds.conf=D:\Course\apache-maven-3.9.15-bin\apache-maven-3.9.15\bin\m2.conf `
  -classpath D:\Course\apache-maven-3.9.15-bin\apache-maven-3.9.15\boot\plexus-classworlds-2.9.0.jar `
  org.codehaus.plexus.classworlds.launcher.Launcher -B -Dtest=ReplanServiceTest test
```

（Bash 工具在本机 PATH 已失效，mvn shell 脚本与 `-f 中文路径` 均不可用；必须用 PowerShell + JBR java 直调 Launcher，三个 `-D` 缺一不可。）

## 6. 遗留与进入 R3 的前置

1. **HTTP 层未冒烟**：`POST /api/plans/{id}/replan/preview` 与 `GET /api/plans/{id}/versions` 需起后端 + JWT + 一条 CONFIRMED 计划，建议与 R4 前端联调合并做。
2. **R3 confirm 待实现**：`FOR UPDATE` 锁 study_plan → 校验 currentVersion 与 hash → 归档旧版本（`UPDATE status='ARCHIVED'`，非物理删）→ 复制阶段 → 插新版本任务 → 逻辑删除旧版本未来 TODO 投影 → 插新版本非 DONE 投影 → `current_version+1` → 写 `replan_log`（含 requestId/snapshotHash）。
3. **前端未接**：预览抽屉、裁剪勾选、409 冲突刷新、版本时间线（R4）。
4. 风险提醒保留：旧版本 DONE 投影指向 ARCHIVED 任务（取消打卡会把 ARCHIVED 改回 DISPENSED），R3 联调需覆盖一条用例确认行为。
