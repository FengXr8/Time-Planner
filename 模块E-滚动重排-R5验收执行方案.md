# 模块 E 滚动重排 R5：端到端验收执行方案

> 版本 v0.3 · 2026-11-07 · 状态：执行中（G1–G4 已落地，可选 E 未做）
> 范围：R3 原子确认 + R4 抽屉的完整验证、缺陷修复和交接更新
> 前置：使用隔离的测试数据；不在计划 66 或其他真实使用计划上执行确认。
> v0.3 变更：新增「必做 0」落地 G2/G3/G4 的前端修复；D 拆为 D1/D2；历史回流缺陷定性并给出修复口径；174 只读基线改为引用历史实测。

## 1. 验收目标

证明滚动重排能安全完成“预览 → 用户确认 → 新版本生效”，并验证以下结果：

- 同一请求超时后以原请求体重试，返回首次提交结果且不重复建版本；不同请求竞争同一基础版本时至多一个成功。
- 旧版本留档、新版本阶段/任务、未来清单投影和 `replan_log` 在一个事务中一致提交；真实数据库故障后的整体回滚列为可选 E。
- 今日、过去、已完成和已跳过的清单项按约定保留；未来未完成任务由新版本接管。
- 预览过期、业务校验失败或数据变化时不产生部分写入。
- 前端确认成功后显示真实结果、关闭抽屉并刷新计划/版本数据；确认前明确区分“系统按容量自动裁剪”与“用户额外裁剪”，未勾选不代表不会被裁剪。

## 2. 开始前需要收口的四个问题

### G1：确认单测覆盖（已收口）

2026-11-07 核对：`ReplanServiceTest` 已有 23 个用例，其中 `confirm()` 覆盖成功写入顺序、同 `requestId` 幂等、同 `requestId` 换 hash/baseVersion 冲突、同 `requestId` 篡改额外裁剪冲突、旧版本冲突、hash 冲突、非法裁剪项、无候选、他计划与 DAO 失败向外传播（事务回滚仍归可选项 E）。后端全量 `mvn test` 为 170 用例通过、1 跳过。R4 构建结果只作前端证据，不替代上述服务测试。

### G2：裁剪勾选与后端自动裁剪语义

前端把 `cutTaskIds` 解释为“用户选择裁剪”；当前后端确认时仍会运行 `dispatchWithCut()`，自动裁掉排不下的 P3/P2。因此，未勾选的任务也可能因系统裁剪进入 `cut_task_ids`。

当前 preview **不能返回系统自动裁剪的任务 ID**：`cuttable` 是全部 P2/P3 候选，`diff.cut` 只有计数。因此纯前端不能将“算法必需裁剪项”逐项列出来。

本期建议采用不改后端的口径：将提示改为“系统还会按容量自动裁剪 N 条 P2/P3 任务”；`cutTaskIds` 解释为用户额外要求裁剪的任务。确认按钮/确认框必须明确说明系统自动裁剪数量及用户额外勾选数量。若要求逐条展示系统自动裁剪名单，需另开后端增量，让 preview 返回 `autoCutTaskIds`（及必要的任务摘要），不能把它列为纯前端验收项。

验收时核对：`cutTaskIds=[]` 仍可能在新版本/`replan_log.cut_task_ids` 产生系统自动裁剪 ID；UI 文案不得暗示未勾选就不会裁剪。该语义确认后再签字。

### G3：前端请求重试需复用完整请求

`uk_plan_request`、snapshot hash CAS 和 `requestId` 先查机制已防止重复建版本。实际风险是：服务端已提交但客户端超时，用户再次点确认会生成新 `requestId`，拿旧 `baseVersion` 得到 409，并可能误以为操作失败。R5 验收点应是：**同一请求体（相同 requestId/baseVersion/hash/cuts）重试返回首次结果 `isNew=false`，UI 明确提示已应用并刷新**。前端需要缓存本次确认 payload，网络结果不确定时重试原 payload；确认成功或 409 后清除。

2026-11-07 端到端发现并修复两处重试缺陷：`ReplanLogMapper.selectByPlanIdRequestId` 的自定义 `SELECT *` 未走 `JacksonTypeHandler`，重试时 `cut_task_ids` 读成 null，导致系统裁剪数从 14 变 0；现显式绑定类型处理器后回放一致。同一 `requestId`、同 hash/baseVersion 但篡改额外裁剪原先会命中幂等返回，现校验“重试裁剪必须落在首次裁剪集合内”，否则 409。

### G4：状态和零排入边界

- 后端只允许 `CONFIRMED` 计划预览/确认；PAUSED 先恢复，UI 入口不可承诺暂停态可直接重排。
- `candidateCount=0` 时不可提交，展示空态。
- 候选不为空但 `placements=0`（例如所有 P1 均无法在截止日前排入）时，当前 UI 按 `dispensedCount === 0` 禁用确认，但服务端允许生成全 DELAYED 新版本。**本方案锁定：允许确认**，因为用户可以选择接受“全延期”结果，再调整容量/期限后重排；按钮应按 `candidateCount > 0` 门禁，并在确认前明确提示“本次 0 条排入，N 条延期”。`candidateCount=0` 才禁用确认。该门禁、零排入警告与 G2 文案、G3 payload 缓存统一在「必做 0」落地。

## 3. 测试数据与保护措施

1. 使用独立测试库或明确标记的临时 CONFIRMED 计划；不在计划 66 或其他真实使用计划上执行确认。
2. 计划 168 当前为 PAUSED，且 resume 受运行时风险策略拦截，不用于 R5 确认。
3. 新建专用 `[R5-TEST]` 计划，使用 RULE 模式生成可重复的任务树并确认下发；准备固定截止日期和周投入。
4. 计划 174 可作现成 v3 容量预览样板，但只用于只读容量对照，不对其执行 confirm。
5. 确认前记录：`study_plan.current_version`、旧版本阶段/任务计数、各状态任务 ID、今日/过去/未来 `daily_task` 行与 deleted/status、`replan_log` 行数。
6. 测试后清理仅限本次专用测试数据；若复用本地库，先导出这些行并保留测试证据。绝不批量清理整个用户或计划数据。

### 最小测试夹具

当前版本至少包含：DONE、未来 TODO 投影、今日 TODO、过去未完成/逾期、DELAYED、PENDING、SKIPPED、P1 未排入、P2/P3 可裁剪任务；另放一条 MANUAL 每日清单任务，确认它不会被重排触碰。至少两阶段，以校验阶段复制和 `sort_order`。

## 4. 执行阶段

### 必做 0：前端三处修复（G2/G3/G4 落地）

1. **G2 文案**：可裁剪区/确认区显示“系统还会按容量自动裁剪 `preview.diff.cut` 条 P2/P3”；`cutTaskIds` 明确标注为“额外裁剪”，不得暗示未勾选就不会裁剪。
2. **G3 重试**：首次提交后缓存完整 payload（`requestId/baseVersion/snapshotHash/cutTaskIds`）；超时、断网或服务端 5xx 时按钮变为「重试确认」，重试原样复用该 payload；成功、409、重新预览或勾选集变化后清除缓存。
3. **G4 门禁**：确认按钮按 `candidateCount > 0` 启用；`dispensedCount === 0 && candidateCount > 0` 时显示“本次 0 条排入，N 条延期，确认后生成全延期版本”。
4. 运行 `npm run build`，并在浏览器手点三种状态：有排入、零排入、仅额外裁剪。

**通过条件**：构建通过；三种状态的文案与按钮门禁符合 G2/G3/G4 口径。

### 必做 A：confirm 单测与静态契约核对

1. 增加 `confirm()` 服务测试，验证行锁读取、hash/CAS 冲突分支、裁剪 ID 子集校验、版本推进、重试返回原结果，以及**同一 `requestId` 但 payload 不一致（hash/baseVersion/cuts 变化）走冲突分支、不得命中幂等返回**。
2. 验证 DAO 失败时异常向外传播、后续写入不执行；真实 DB 回滚归可选项 E。
3. 核对响应字段：`fromVersion/newVersion/doneKeptCount/dispensedCount/cutCount/delayedCount/isNew`；重排日志结果计数列均有值。
4. 运行后端相关单测和全量测试，记录命令、用例数、失败/跳过数；R3 此前未运行的验证不得写成通过。

**通过条件**：相同请求重试返回已提交结果；错误分支不触发后续写入；R3 confirm 有独立测试覆盖。

### 必做 B：数据库迁移与 HTTP 预览基线

1. 在目标测试库对最新版 `schema_replan.sql` 幂等执行一次。
2. 用 `information_schema` 确认 `request_id`、`snapshot_hash`、`result_done_count`、`result_dispensed_count`、`result_delayed_count` 和唯一键 `uk_plan_request(plan_id, request_id)` 均已存在。
3. 启动后端/前端并确认连接的是测试库和预期 MySQL 端口。
4. 对测试计划调用 preview、versions；比较调用前后快照，确认 preview 不写 `plan_task`、`daily_task`、`study_plan.current_version` 或 `replan_log`。

**通过条件**：迁移可重复执行；接口返回结构与组件读取字段一致；预览全程无业务写入。

### 必做 C：确认写入与幂等

1. 从测试 UI 打开 CONFIRMED 计划，查看预览、选择一项允许的额外裁剪，确认应用。
2. 检查响应版本号和计数；`study_plan.current_version` 只加 1；`replan_log` 新增一行，结果计数与新版本任务状态相符。
3. 检查旧版本任务变为 ARCHIVED；阶段在新版本复制；DONE 保持 DONE；未排入项为 DELAYED；CUT ID 只记日志、不进入新版本任务。
4. 检查清理由 `logicalDeleteFutureTodoProjections(planId, fromVersion, today)` 执行：仅旧版本未来 TODO 的 PLAN 投影逻辑删除；新版本 DISPENSED 每项有且仅有一条活动投影；今日、过去、DONE、SKIPPED、MANUAL 投影不被该清理触碰。保存按计划/版本/日期/状态分组的前后 SQL 证据。
5. 用**完全相同**的 `requestId` 和请求体再次调用 confirm：响应 `isNew=false`，版本号/计数与首次完全相同，数据库无新增版本、日志或投影。
6. 使用不同 `requestId` 但相同旧 `baseVersion` 再调用：HTTP 409，数据库无变化。

**通过条件**：数据库状态与响应、版本时间线、前端成功提示三者一致。

### 必做 D1：冲突、权限与容量

1. 取一份预览后，通过每日清单把一个未来 TODO 改为 DONE 或 SKIPPED，再提交旧 hash；应返回 HTTP 409，刷新后预览反映新状态，无版本/日志/投影残留。
2. 传旧 `baseVersion`、错误 hash、P1 裁剪 ID、非候选 ID、重复裁剪 ID、**同 `requestId` 但 payload 被篡改**；分别验证 409 或业务校验响应，确认无写入。
3. 空候选预览不得确认；零 placements 但 candidateCount>0 时允许确认全延期版本，提示明确，按钮不得按 dispensedCount 禁用。
4. 暂停计划、完成计划和跨用户 planId：验证后端门禁及数据隔离；重排入口仅对 CONFIRMED 显示，PAUSED 提示先恢复。
5. 用户连续点击确认和双标签页用不同 requestId 同时确认同一 baseVersion：最多一个产生新版本，另一个收到 409；日志唯一约束无重复。
6. 版本时间线逐字段对照 `/versions` 返回值、`replan_log` 与 UI：`fromVersion/toVersion/windowDays/completionRate/delayedCount/actualDailyMinutes` 一致，当前版本标记正确。
7. 容量回归：174 的基线（weeklyHours=5 → `38 cut / 58 delayed / 0 placements`；20h → `58 placements`）来自 2026-11-07 实测记录，**仅作只读对照，不在 174 上复测、不再修改其参数**；用 `[R5-TEST]` 同一任务树/截止日复测并记录差异。当前 174 已是 20h/v3，5h 基线不可再现场复现，只能引用历史证据。

**通过条件**：冲突/拒绝分支无部分提交，UI 没有把失败显示为成功。

### 必做 D2：版本留档与历史回流

8. 对 `[R5-TEST]` 连续重排生成 v2、v3；检查 v1/v2 留档、v3 当前标志正确；对 v1→v2 的旧 `requestId` 重试，断言返回的计数与 `replan_log.result_done_count/result_dispensed_count/result_delayed_count` 首次冻结值逐字段相等，不得按当前 ARCHIVED 状态重算。
9. **历史回流缺陷（已修复，2026-11-07）**：`PlanTaskMapper.updateStatusByDailyTask` 原先为无条件 `UPDATE plan_task SET status=#{status} WHERE id=#{id}`。重排归档后，用户撤销**今日/过去**的 DONE 打卡，会把旧版本 `ARCHIVED` 任务改回 `DISPENSED`（旧版未来投影已被软删，不受影响）。
   - 已落地口径：SQL 增加 `AND status IN ('DISPENSED','DONE')`；服务层回流前再校验 `plan_task` 状态，仅活动投影可同步。
   - 回归证据：`DailyTaskServiceTest` 新增 ARCHIVED 不复活用例；计划 176 上构造旧版本每日项改 DONE，`plan_task` 保持 ARCHIVED，当前版本 DONE↔DISPENSED 正常。
10. 检查投影 upsert 冲突和 MySQL 唯一键：同一新计划任务/日期不能出现两条活动投影。

**通过条件**：历史版本可追溯；ARCHIVED 不被用户操作复活或改写；第 9 条缺陷已修复并回归。

### 可选 E：真实数据库故障注入回滚

仅在隔离测试库执行：在日志落库等事务后段注入失败，确认归档、阶段/任务复制、投影替换、版本更新和日志写入整体回滚。该项不作为 R5 必做签字的阻塞条件；A 的 DAO 异常测试仍是必做。

### F 收尾：交接与证据

- 保存测试计划 ID、关键请求/响应（脱敏 token）、SQL 前后计数、浏览器截图、测试命令与结果。
- 更新 R2/R1/R5 说明和《项目交接文档》：明确标记 R3、R4、R5 的实际状态，删除“confirm 待实现”等过时描述。
- 删除仅本轮生成的临时日志/夹具；保留数据库迁移脚本和可复现测试。

## 5. 验收矩阵（最终签字表）

| 项 | 预期 | 证据 |
|---|---|---|
| 预览只读 | 业务行数/状态不变 | 前后 SQL 快照 |
| 首次确认 | 单次 vN→vN+1，树、投影、日志一致 | API 响应 + SQL |
| 同请求重试 | `isNew=false`，原结果一致 | 两次响应 + 唯一键计数 |
| 同 requestId 篡改 payload | 走冲突分支，不返回幂等结果 | 响应 + SQL |
| 超时重试（UI） | 复用同一 payload/requestId，返回首次结果并提示已应用 | 两次请求 + 界面截图 |
| 自动裁剪语义 | 确认区展示系统自动裁剪数；未勾选也可能被裁 | 界面截图 + `cut_task_ids` |
| 旧快照/旧版本 | HTTP 409，零残留 | 响应 + SQL |
| 非法裁剪 | 业务拒绝，零残留 | 响应 + SQL |
| 并发确认 | 一个成功、其余冲突 | 并发调用日志 + 版本数 |
| 零 placements | candidateCount>0 可确认全延期版本；明确警告 | 界面 + API + 新版本状态 |
| 容量基线 | 174 历史基线仅只读引用；`[R5-TEST]` 同任务树复测结果与基线一致 | 历史记录 + preview 响应对照 |
| 入口门禁 | UI 仅 CONFIRMED；PAUSED 后端拒绝 | 浏览器 + API 响应 |
| 版本时间线 | 窗口/完成率/延期/日均与 `replan_log` 一致 | API + SQL + UI |
| 历史回流 | 撤销今日/过去 DONE 后 ARCHIVED 不被复活/改写（缺陷修复后） | 打卡前后任务状态 |
| UI 成功/失败 | 刷新、提示和服务端状态一致 | 浏览器录屏/截图 |
| 回归 | 后端全量测试、前端 build 通过 | 命令输出 |
| 可选回滚 | 故障后所有写入回滚 | 隔离库故障注入前后快照 |

## 6. 完成定义与建议耗时

R5 必做通过须满足：G1–G4 均已按本稿收口；必做验收矩阵有证据；无未解释的任务/投影/日志数量差异；用户数据未被测试污染；交接文档更新。可选 E 单独记录，不影响必做签字。

建议必做约 1.75 人天：0（前端三修复 + 构建）0.25 天，A 0.5 天，B/C 0.5 天，D1/D2 0.5 天。可选 E 另估 0.25–0.5 天；D2 第 9 条的历史回流修复另计 0.25 天。若发现历史回流或确认链路缺陷，先修复并重跑相关必做项，再签字。

## 7. 执行记录（2026-11-07）

- 后端：`mvn test` 170 用例通过、0 失败、1 跳过（`LlmBatchRunnerTest`）；`ReplanServiceTest` 23 个用例，含 10 个 confirm 相关用例。
- 前端：`npm run build` 通过（仅既有 chunk 体积告警）。
- 迁移：在临时库 `time_planner_r5_check` 模拟全新安装，先执行 `schema_module_d.sql` 建 `replan_log` 基线（含 `cut_task_ids`），再执行 `schema_replan.sql`；后者重复执行 6 条 DDL 均命中 `already exists`。核对结果：6 个目标列齐全、`uk_plan_request(plan_id, request_id)` 两列唯一索引存在；重复 `(plan_id, request_id)` 插入报 1062，`request_id IS NULL` 的历史行不受唯一约束。临时库已删除。
- 隔离测试计划：`[R5-TEST]` 计划 176（RULE），v1→v6 共 5 次确认；v1–v5 为 `ARCHIVED`，v6 为当前版本；`replan_log` 5 行，v2→v3 行 `cut_task_ids` 含 14 条系统裁剪 ID，`result_*` 冻结计数重试一致。
- 分支：旧 hash 409；同 `requestId` 篡改额外裁剪 409；原 payload 重试 `isNew=false` 且 `cutCount` 与首提一致。
- 投影：v5 的 22 条未来投影全部 `deleted=1`，v6 的 22 条全部活动；零排入版本 v3/v4 无活动投影。
- 历史回流：旧版本每日项改 DONE 后 `plan_task` 保持 `ARCHIVED`；当前版本 DONE→DISPENSED 回流正常。
- 提交：`35544e3`（D2#9）、`781458c`（滚动重排）、`38f9dff`（复习链路移除）、`37317ce`（对话层）、`b6400ac`（分类/时间块测试）。
