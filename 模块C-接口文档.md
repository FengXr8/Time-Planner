# 模块 C · 每日清单与打卡 接口文档

> 适用版本：`time-planner 0.0.1-SNAPSHOT`（模块 C 已冻结：后端 `a2ce074`、前端 `9ed91d5`、单元测试 16 项通过）
> 代码位置：`time-planner/src/main/java/com/timeplanner/controller/DailyTaskController.java`

---

## 1. 通用约定

### 1.1 基础信息

| 项 | 值 |
|---|---|
| Base URL | `http://localhost:8080/api` |
| 数据格式 | `application/json; charset=utf-8` |
| 认证方式 | 请求头 `Authorization: Bearer <token>`（token 由 `/api/auth/login` 获取） |
| 日期格式 | `yyyy-MM-dd`（如 `2026-10-30`） |
| 日期时间格式 | ISO-8601（如 `2026-10-30T10:20:00`） |

### 1.2 统一响应

所有接口（包括鉴权失败）均返回同一结构：

```json
{
  "code": 0,
  "message": "success",
  "data": {}
}
```

- `code = 0` 表示成功，非 0 表示失败
- 业务失败（1006 / 1008 / 1009 等）HTTP 状态仍为 **200**，前端按 `code` 分支处理
- 鉴权失败（401 / 403）HTTP 状态与 `code` 一致

### 1.3 权限码

| 权限码 | 覆盖接口 | 预置角色 |
|---|---|---|
| `task:view` | 查询清单、查询统计 | ROLE_USER、ROLE_ADMIN |
| `task:edit` | 新增、修改、状态变更、删除 | ROLE_USER、ROLE_ADMIN |

权限采用 `@RequirePermission` 注解 + 拦截器校验；权限码已在 `schema_basic_permissions.sql` 预置，模块 C 未新增权限码。

### 1.4 错误码

| code | HTTP | 含义 |
|---|---|---|
| 0 | 200 | 成功 |
| 400 | 200 | 参数校验失败 / 请求体不是合法 JSON |
| 401 | 401 | 未登录、token 缺失或已过期 |
| 403 | 403 | 已登录但缺少所需权限码 |
| 404 | 200 | 资源/接口不存在 |
| 405 | 200 | 请求方法不支持 |
| 415 | 200 | Content-Type 不支持 |
| 1006 | 200 | 任务不存在，或不属于当前用户（跨用户访问） |
| 1008 | 200 | PLAN 任务内容只读：不允许修改内容或删除 |
| 1009 | 200 | 状态不合法（仅支持 TODO / DONE / SKIPPED） |
| 500 | 200 | 服务器内部错误 |

> 越权返回 1006 而不是 403，是为了不泄露“该 ID 是否存在”。

---

## 2. 数据模型

### 2.1 DailyTaskVO（每日任务）

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | number | 任务 ID |
| `taskDate` | string | 任务日期 `yyyy-MM-dd` |
| `title` | string | 任务标题 |
| `source` | string | `MANUAL` 手工任务 / `PLAN` 计划下发 |
| `planTaskId` | number \| null | 关联计划任务 ID，`MANUAL` 为 `null` |
| `estMinutes` | number \| null | 预估时长（分钟） |
| `priority` | number \| null | 1-核心 2-重要 3-可选 |
| `status` | string | `TODO` / `DONE` / `SKIPPED` |
| `completedAt` | string \| null | 完成时间，仅 `DONE` 非空 |
| `sortOrder` | number | 排序号，升序在前 |

### 2.2 DailyDayStatVO（单日快照）

| 字段 | 类型 | 说明 |
|---|---|---|
| `date` | string | 统计日期 |
| `total` | number | 当日任务总数（不含已删除） |
| `done` | number | 已完成数 |
| `skipped` | number | 已跳过数（计入分母、不计入分子） |
| `completionRate` | number | 完成率百分比 `0-100`，保留 2 位小数 |
| `success` | boolean | 当日是否达标 |

### 2.3 DailyStatsVO（统计视图）

| 字段 | 类型 | 说明 |
|---|---|---|
| `date` | string | 查询日期 |
| `todayStats` | DailyDayStatVO | 当日实时快照 |
| `currentStreak` | number | 展示用连续成功天数（口径见 4.2） |
| `history` | DailyDayStatVO[] | 近 7 天快照，按日期升序，末项为查询日 |

### 2.4 CheckinMonthSummaryVO（打卡热力日历）

| 字段 | 类型 | 说明 |
|---|---|---|
| `month` | string | 月份 `yyyy-MM` |
| `days` | DaySummary[] | 当月有任务的日子，按日期升序；无任务的日期不出现 |
| `summary` | Summary | 月汇总 + 全历史汇总 |

`DaySummary`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `date` | string | 日期 `yyyy-MM-dd` |
| `totalCount` | number | 当日任务总数 |
| `doneCount` | number | 当日已完成数 |
| `completionRate` | number | 完成率百分比 `0-100` |
| `level` | number | 热力档位：`0` 未打卡 / `1` 少量 / `2` 一般 / `3` 很棒 |

`Summary`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `checkinDays` | number | 本月 `done_count > 0` 的天数 |
| `longestStreak` | number | 该用户全历史 `MAX(streak)` |
| `totalMinutes` | number | 该用户全历史 `time_block` 时长合计（分钟） |

---

## 3. 接口详情

### 3.1 查询某日清单

`GET /api/daily-tasks?date=2026-10-30`

权限：`task:view`

| 参数 | 位置 | 必填 | 说明 |
|---|---|---|---|
| `date` | query | 否 | 缺省为今天 |

响应 `data`：`DailyTaskVO[]`

```json
{
  "code": 0,
  "message": "success",
  "data": [
    {
      "id": 1,
      "taskDate": "2026-10-30",
      "title": "高数第三章习题",
      "source": "MANUAL",
      "planTaskId": null,
      "estMinutes": 60,
      "priority": 1,
      "status": "TODO",
      "completedAt": null,
      "sortOrder": 0
    }
  ]
}
```

### 3.2 查询当日统计

`GET /api/daily-tasks/stats?date=2026-10-30`

权限：`task:view`

| 参数 | 位置 | 必填 | 说明 |
|---|---|---|---|
| `date` | query | 否 | 缺省为今天 |

响应 `data`：`DailyStatsVO`

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "date": "2026-10-30",
    "todayStats": {
      "date": "2026-10-30",
      "total": 2,
      "done": 2,
      "skipped": 0,
      "completionRate": 100.00,
      "success": true
    },
    "currentStreak": 3,
    "history": [
      { "date": "2026-10-24", "total": 0, "done": 0, "skipped": 0, "completionRate": 0.00, "success": false },
      { "date": "2026-10-25", "total": 1, "done": 1, "skipped": 0, "completionRate": 100.00, "success": true },
      { "date": "2026-10-26", "total": 0, "done": 0, "skipped": 0, "completionRate": 0.00, "success": false },
      { "date": "2026-10-27", "total": 2, "done": 1, "skipped": 0, "completionRate": 50.00, "success": false },
      { "date": "2026-10-28", "total": 1, "done": 1, "skipped": 0, "completionRate": 100.00, "success": true },
      { "date": "2026-10-29", "total": 0, "done": 0, "skipped": 0, "completionRate": 0.00, "success": false },
      { "date": "2026-10-30", "total": 2, "done": 2, "skipped": 0, "completionRate": 100.00, "success": true }
    ]
  }
}
```

> `history` 中 `total = 0` 表示当天无任务；该日不产生统计行。

### 3.3 新增手工任务

`POST /api/daily-tasks`

权限：`task:edit`

请求体：

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `taskDate` | string | 是 | `yyyy-MM-dd` |
| `title` | string | 是 | 非空，≤ 200 字，首尾空格会被去除 |
| `estMinutes` | number | 否 | ≥ 1 |
| `priority` | number | 否 | 1-3 |
| `sortOrder` | number | 否 | 缺省 0 |

```json
{
  "taskDate": "2026-10-30",
  "title": "高数第三章习题",
  "estMinutes": 60,
  "priority": 1
}
```

响应 `data`：新建的 `DailyTaskVO`（`source` 固定为 `MANUAL`，`status` 固定为 `TODO`）。

服务端行为：插入任务并**在同一事务内**重算该日至今天的统计快照。

### 3.4 修改任务内容

`PUT /api/daily-tasks/{id}`

权限：`task:edit`

请求体：同 3.3（`taskDate`、`title` 必填；`sortOrder` 不传则保留原值）。

响应 `data`：更新后的 `DailyTaskVO`。

限制：
- 仅 `source = MANUAL` 可修改；`PLAN` 任务返回 **1008**
- `source`、`planTaskId` 不可通过本接口修改
- 修改日期时，从“旧日期与新日期中较早的一天”开始重算到今天的统计

### 3.5 状态变更（打卡 / 撤销 / 跳过）

`PUT /api/daily-tasks/{id}/status`

权限：`task:edit`

请求体：

```json
{ "status": "DONE" }
```

| `status` | 语义 |
|---|---|
| `TODO` | 待办（用于撤销完成或恢复跳过） |
| `DONE` | 完成，写入 `completedAt` |
| `SKIPPED` | 跳过，清空 `completedAt` |

响应 `data`：更新后的 `DailyTaskVO`。

限制：
- `MANUAL` 与 `PLAN` 任务都允许状态变更
- 非法状态返回 **1009**
- 每次变更在同一事务内重算该日至今天的统计

### 3.6 删除任务

`DELETE /api/daily-tasks/{id}`

权限：`task:edit`

响应 `data`：`null`

限制：
- 仅 `source = MANUAL` 可删除；`PLAN` 任务返回 **1008**
- 删除后重算该日至今天的统计；若该日已无任务，对应 `checkin_stat` 行会被删除

### 3.7 打卡热力日历

`GET /api/daily-tasks/checkin-summary?month=2026-12`

权限：`task:view`

| 参数 | 位置 | 必填 | 说明 |
|---|---|---|---|
| `month` | query | 是 | `yyyy-MM`；格式非法返回 **1009** |

响应 `data`：`CheckinMonthSummaryVO`

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "month": "2026-12",
    "days": [
      { "date": "2026-12-01", "totalCount": 3, "doneCount": 3, "completionRate": 100.00, "level": 3 },
      { "date": "2026-12-02", "totalCount": 2, "doneCount": 1, "completionRate": 50.00, "level": 2 },
      { "date": "2026-12-03", "totalCount": 2, "doneCount": 0, "completionRate": 0.00, "level": 0 }
    ],
    "summary": { "checkinDays": 2, "longestStreak": 12, "totalMinutes": 809 }
  }
}
```

业务说明：
- `days` 直接读 `checkin_stat` 月度快照，只返回有任务的日子；未来日期不会产生快照，前端按日期自行显示「已排期」样式
- `level` 档位：`done_count = 0 → 0`；`completionRate < 50 → 1`；`50 ≤ rate < 100 → 2`；`rate = 100 → 3`
- `checkinDays` 只统计 `done_count > 0` 的天数
- `longestStreak` 取全历史 `MAX(streak)`，`totalMinutes` 用单条 `SUM` 聚合查询，不拉明细

---

## 4. 业务规则

### 4.1 完成率与达标判定

```text
完成率 = DONE 数 / 当日任务总数 × 100%（保留 2 位小数）
达标   = 全部完成 或 完成率 ≥ 80%
```

- `SKIPPED` 计入分母、不计入分子
- 当日无任务时：`total = 0`、`completionRate = 0`、`success = false`，且**不落统计行**

### 4.2 连续打卡口径

- **无任务日**：不中断也不增加，连续天数只按相邻有效日累计
- **当天尚未达标**：`currentStreak` 返回截至昨天的连续天数，不会提前清零
- **当天已达标**：`currentStreak` 含今天
- 未来日期不参与计算
- 结算公式（写入 `checkin_stat.streak`）：

```text
当天无任务        → 不产生统计行
当天未达标        → streak = 0
当天达标 + 上一有效日达标 → streak = 上一有效日 streak + 1
当天达标 + 否则           → streak = 1
```

示例：成功 → 失败 → 成功，第三天连续天数为 **1**；成功 → 无任务 → 成功，第三天为 **2**。

### 4.3 数据归属

- `userId` 只从 JWT 中解析（`currentUserId`），不接受前端传入
- 任务不属于当前用户时统一返回 **1006**，不区分“不存在”与“无权限”

### 4.4 一致性与事务

新增、删除、改日期、状态变更均在同一事务内触发：

```text
重算范围 = [变更日, 今天]
逐日重算：total = 0 → 删除该日统计行；否则更新/插入快照
上一有效日的 streak 在重算过程中向后传递
```

### 4.5 PLAN 任务边界

`daily_task` 是计划任务的“日投影”，模块 C 不允许从每日清单反写计划内容：

- `MANUAL`：可改内容、可删除
- `PLAN`：仅允许状态变更；内容修改/删除由模块 E 的计划重排处理

### 4.6 定时任务

- `DailyTaskDispatchJob` 每天 `00:30`（`Asia/Shanghai`）触发
- 当前装配的是 `NoOpDailyTaskDispatchService`，只记录日志并返回 0
- 定位为**调度扩展点已预留**，实际的“计划任务按日下发”在模块 E 接入后替换实现
- 模块 C **不提供**手动触发 dispatch 的 HTTP 接口，避免普通用户形成越权入口

### 4.7 模块 E 计划侧接口同步（学习计划页）

学习计划页（拾光风列表模式）消费下列两处计划侧接口变更，与模块 C 的每日清单 / 日历数据并列展示：

1. `PlanProgressVO` 追加字段 `nextTaskTitle`（`String`，可空）
   - 取该计划已下发（`DISPENSED`，且 `status != DONE`）任务中 `dispensed_date` 最早且 `>= 今天` 的一条标题；
   - 若无未来未完成任务：存在已下发任务 → `已全部完成`，无任何已下发任务 → `待下发`，计划无任务 → `null`；
   - 用于学习计划卡片「下一项任务：xxx」展示，`GENERATING / DRAFT / FAILED` 状态卡片不显示该字段。
2. 新增 `GET /api/plans/recent-dispatch`（权限 `plan:view`）
   - 一条 SQL（`UNION ALL` 各 `LIMIT 1`，禁止全量拉取）：优先最近一条 `replan_log`（join `study_plan.title` 按当前用户过滤），返回 `{ planTitle, toVersion, taskCount(result_dispensed_count), createdAt }`；
   - 无 `replan_log` 时兜底最近确认（`CONFIRMED` 且 `current_version > 0`，按 `updated_at` 最新）的计划，返回 `{ planTitle, taskCount: null, createdAt }`；
   - 都没有返回 `null`，前端据此隐藏底部「最近调度结果」横幅。

---

## 5. 调用示例

```bash
# 1. 登录获取 token
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"demo","password":"123456"}'

# 2. 查询今日清单
curl "http://localhost:8080/api/daily-tasks?date=2026-10-30" \
  -H "Authorization: Bearer <token>"

# 3. 新增任务
curl -X POST http://localhost:8080/api/daily-tasks \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{"taskDate":"2026-10-30","title":"高数第三章习题","estMinutes":60,"priority":1}'

# 4. 打卡
curl -X PUT http://localhost:8080/api/daily-tasks/1/status \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{"status":"DONE"}'

# 5. 查询统计
curl "http://localhost:8080/api/daily-tasks/stats?date=2026-10-30" \
  -H "Authorization: Bearer <token>"
```

---

## 6. 数据库依赖

| 表 | 用途 | 脚本 |
|---|---|---|
| `daily_task` | 每日任务（`UNIQUE(plan_task_id, task_date)` 保证计划下发幂等） | `db/schema_module_c.sql` |
| `checkin_stat` | 每日统计快照（`UNIQUE(user_id, stat_date)`） | `db/schema_module_c.sql` |

两个脚本均使用 `CREATE TABLE IF NOT EXISTS`，可重复执行，不修改已有表结构。

---

## 7. 前端交互伪代码

对应实现：`time-planner-web/src/views/DailyTaskView.vue`、`src/api/dailyTask.js`、`src/utils/request.js`。

### 7.1 页面状态

```text
state:
  date        : string = 今天（yyyy-MM-dd）
  list        : DailyTaskVO[] = []
  stats       : { todayStats, currentStreak, history } = 空对象
  loading     : boolean = false      // 清单/统计加载中
  saving      : boolean = false      // 表单提交中
  dialog      : boolean = false      // 新增/编辑弹窗
  editingId   : number | null = null // null 表示新增
  form        : { title, estMinutes = 30, priority = 2 }

派生值:
  today     = stats.todayStats
  rateText  = (today.completionRate ?? 0) + '%'
  dotClass(d) = d.total == 0 ? 'none' : d.success ? 'ok' : 'bad'
```

### 7.2 请求与错误处理（统一拦截器）

```text
请求前: token 存在则注入 Authorization: Bearer <token>
响应:
  code == 0        → 直接返回 data
  code != 0        → ElMessage.error(message) + reject，页面保留上一次数据
HTTP 错误:
  401 → 清空登录态 + 跳转 /login + 提示「登录已过期，请重新登录」
  403 → 提示后端 message 或「无访问权限」
  超时 → 提示「请求超时，请检查后端服务是否已启动」
  其他 → 提示「网络异常，无法连接后端服务」
```

> 页面层不再重复弹错误提示；`reload()` 只用 `try/finally` 复位 `loading`，失败时不清空已有列表。

### 7.3 加载与切换日期

```text
async reload():
  loading = true
  try:
    [tasks, stat] = await Promise.all([
      GET /daily-tasks?date=date,
      GET /daily-tasks/stats?date=date
    ])
    list  = tasks
    stats = stat
  finally:
    loading = false

onMounted        → reload()
日期选择器 change → reload()
```

### 7.4 新增与编辑

```text
openCreate():
  editingId = null
  form = { title: '', estMinutes: 30, priority: 2 }
  dialog = true

openEdit(row):
  editingId = row.id
  form = { title: row.title, estMinutes: row.estMinutes || 30, priority: row.priority || 2 }
  dialog = true

async submit():
  if form.title.trim() == '':
    ElMessage.warning('请填写任务标题'); return
  payload = {
    taskDate : date,              // 始终为当前查看日期
    title    : form.title.trim(),
    estMinutes: form.estMinutes,
    priority : form.priority
  }
  saving = true
  try:
    if editingId != null:
      PUT /daily-tasks/{editingId}  (payload)   // 编辑
    else:
      POST /daily-tasks             (payload)   // 新增
    dialog = false
    await reload()
  finally:
    saving = false
```

### 7.5 打卡与撤销

```text
async onToggle(row, checked):
  target = checked ? 'DONE' : 'TODO'
  await PUT /daily-tasks/{row.id}/status { status: target }
  await reload()

复选框绑定:
  model-value = (row.status == 'DONE')
  disabled    = (row.status == 'SKIPPED')
```

> 不做乐观更新：状态以服务端返回为准，随后整页刷新清单与统计，避免完成率/连续天数与任务状态不一致。

### 7.6 跳过、恢复与删除

```text
async onSkip(row):
  await PUT /daily-tasks/{row.id}/status { status: 'SKIPPED' }
  await reload()

async onRestore(row):
  await PUT /daily-tasks/{row.id}/status { status: 'TODO' }
  await reload()

async onDelete(row):
  await ElMessageBox.confirm('确认删除该任务？')   // 取消则终止，不发请求
  await DELETE /daily-tasks/{row.id}
  await reload()
```

按钮可见性：

```text
编辑 / 删除按钮 → 仅 row.source == 'MANUAL' 显示
补记入口       → 仅 row.status == 'DONE' 显示；无记录为「补记时间」，已有记录为「编辑补记」
PLAN 任务      → 只显示「计划」标签，仅允许勾选/跳过/补记时间
```

### 7.7 统计渲染

```text
完成率卡片   ← stats.todayStats.completionRate
连续天数卡片 ← stats.currentStreak          // 后端已处理“今天未完成不清零”
7 天圆点    ← stats.history 依次遍历
               total == 0 → 灰；success → 绿；否则 → 红
悬停提示     ← 「yyyy-MM-dd 无任务」或「完成 done/total（达标）」
```

### 7.8 打卡后补记时间（新增 / 编辑）

定位：打卡只变更任务状态，时间记录由用户二次确认后单独写入；**补记失败不回滚打卡**。

关联：任务 ID 写入时间块的 `source` 字段（形如 `task:29`），备注固定为 `打卡补记：内容`，**备注中不出现任务 ID**；按 source 匹配，任务改名、备注改写都不影响关联。

```text
页面加载:
  reload() 后若具备 timeblock:view：
    blocks = GET /time-blocks?date=当前日期
    按 block.source 中的任务 ID（task:{id}）建立 map
  无 timeblock:view 时 map 为空（降级，不影响清单）

入口:
  仅 row.status == 'DONE' 显示
  无补记记录 → 「补记时间」；已有记录 → 「编辑补记」

openRecord(row):
  若已有记录 block:
    editingBlockId = block.id，回填分类/日期/起止时间/备注内容（去掉「打卡补记：」前缀）
  否则 editingBlockId = null，按以下规则预填:
    开始 = completedAt 同日 ? 其 HH:mm : 当天当前时刻 / 历史日 09:00
    结束 = 开始 + estMinutes（默认 30）；当天且晚于当前时刻 → 截断到当前时刻
  备注默认任务标题

submitRecord():
  校验（按顺序）:
    分类 / 起止时间必填
    日期不得晚于今天 → 「补记时间不能晚于当前时间」
    结束时间必须晚于开始时间
    当天结束时间不得晚于当前时刻
  taskId = 当前任务 ID；note = 「打卡补记：备注内容或任务标题」，总长 ≤ 200
  editingBlockId != null ? PUT /time-blocks/{id} : POST /time-blocks
  成功 → 关闭弹窗并 reload()（按钮随即变为「编辑补记」）
  失败 → 拦截器提示（1004 时段重叠 / 403 无 timeblock:edit），弹窗保留
```

> 后端在 create 时按 `taskId` 写 `source = task:{id}`（为空则 `manual`）；update 仅在请求带 `taskId` 时改写 source，普通编辑不会打断已有补记关联。带 `taskId` 的请求若 `endTime` 晚于服务器当前时刻，后端直接返回 **1001「补记时间不能晚于当前时间」**（二次校验，前端校验不可信）；不带 `taskId` 的普通录入不受此限制。旧数据（备注含 `[#任务ID]`）已一次性迁移为 `source=task:{id}` + 干净备注。

---

## 8. 前端交互时序图

### 8.1 打开页面 / 切换日期

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant V as 每日清单页
    participant R as request.js
    participant C as DailyTaskController
    participant S as DailyTaskService
    participant D as MySQL

    U->>V: 打开页面或选择日期
    Note over V: loading = true
    par 清单
        V->>R: GET /daily-tasks?date
        R->>C: Authorization: Bearer token
        C->>S: list(userId, date)
        S->>D: select daily_task
        D-->>S: 任务列表
        S-->>C: List<DailyTaskVO>
        C-->>R: {code:0, data}
    and 统计
        V->>R: GET /daily-tasks/stats?date
        R->>C: Authorization: Bearer token
        C->>S: stats(userId, date)
        S->>D: select checkin_stat（近 7 天）
        D-->>S: 统计快照
        S-->>C: DailyStatsVO
        C-->>R: {code:0, data}
    end
    R-->>V: 两份 data
    Note over V: loading = false
    V-->>U: 渲染清单、完成率、连续天数、7 天圆点
```

### 8.2 打卡 / 撤销（状态变更）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant V as 每日清单页
    participant R as request.js
    participant C as DailyTaskController
    participant S as DailyTaskService
    participant K as CheckinStatService
    participant D as MySQL

    U->>V: 勾选复选框（DONE）或取消勾选（TODO）
    V->>R: changeDailyTaskStatus(id, target)
    R->>C: PUT /daily-tasks/{id}/status
    C->>S: changeStatus(userId, id, target)
    S->>D: 校验归属并更新 status / completed_at
    S->>K: recalcRange(userId, taskDate, 今天)
    Note over S,K: 同一事务，任一失败整体回滚
    K->>D: 逐日 upsert checkin_stat / 删除无任务日行
    K-->>S: 重算完成
    S-->>C: DailyTaskVO
    C-->>R: {code:0, data}
    R-->>V: 更新后的任务
    V->>V: reload()
    V->>R: Promise.all(清单, 统计)
    R-->>V: 最新清单与统计
    V-->>U: 完成率、连续天数、7 天圆点同步刷新
```

> 撤销完成时若当天不再达标，`currentStreak` 回落到截至昨天的值，页面不会出现突然归零。

### 8.3 新增任务

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant V as 每日清单页
    participant R as request.js
    participant C as DailyTaskController
    participant S as DailyTaskService
    participant K as CheckinStatService
    participant D as MySQL

    U->>V: 点「新增」→ 填写标题/预估/优先级 → 保存
    alt 标题为空
        V-->>U: warning「请填写任务标题」，不发请求
    else 校验通过
        V->>R: POST /daily-tasks
        R->>C: {taskDate, title, estMinutes, priority}
        C->>S: create(userId, req)
        S->>D: insert daily_task（MANUAL / TODO）
        S->>K: recalcRange(userId, 该日, 今天)
        K->>D: upsert checkin_stat / 删除无任务日行
        S-->>C: DailyTaskVO
        C-->>R: {code:0, data}
        R-->>V: 新任务
        V->>V: 关闭弹窗
        V->>R: reload()
        R-->>V: 最新清单与统计
        V-->>U: 新任务入列，完成率与连续天数更新
    end
```

### 8.4 删除任务

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant V as 每日清单页
    participant R as request.js
    participant C as DailyTaskController
    participant S as DailyTaskService
    participant K as CheckinStatService
    participant D as MySQL

    U->>V: 点删除（仅 MANUAL 任务有此按钮）
    V->>U: 二次确认弹窗
    alt 取消
        U-->>V: 终止，不发请求
    else 确认
        V->>R: DELETE /daily-tasks/{id}
        R->>C: Authorization: Bearer token
        C->>S: delete(userId, id)
        alt source == PLAN（绕过界面直接调接口）
            S-->>C: 抛出 1008
            C-->>R: {code:1008}
            R-->>V: reject + ElMessage.error
        else source == MANUAL
            S->>D: 逻辑删除 deleted = 1
            S->>K: recalcRange(userId, 该日, 今天)
            K->>D: 该日无任务 → 删除 checkin_stat 行
            S-->>C: 成功
            C-->>R: {code:0}
            R-->>V: data
            V->>V: reload()
            V-->>U: 列表移除该任务，连续天数可能回落
        end
    end
```

---

## 9. 变更记录

| 日期 | 说明 |
|---|---|
| 2026-10-30 | 模块 C 接口首次交付：6 个接口、打卡统计口径、PLAN 只读约束、调度扩展点 |
| 2026-10-30 | 补充前端交互伪代码（7 节）与 4 张时序图（8 节） |
| 2026-10-30 | 新增 7.8「打卡后补记时间」：打卡与时间记录解耦，复用模块 B 接口 |
| 2026-10-30 | 补记支持编辑与重复补记拦截：备注内嵌任务 ID、当天不得晚于当前时刻 |
| 2026-10-30 | 补记关联改存 `time_block.source`（`task:{id}`），备注只保留「打卡补记：内容」，备注中不再出现任务 ID |
| 2026-10-30 | 后端新增二次校验：带 `taskId` 的补记若 `endTime` 晚于当前时刻返回 1001 |
| 2026-12-03 | 新增 `GET /api/daily-tasks/checkin-summary`：打卡热力日历月度档位 + 本月打卡 / 最长连续 / 累计时长汇总 |
| 2026-12-03 | 计划侧同步（4.7）：`PlanProgressVO` 追加 `nextTaskTitle`；新增 `GET /api/plans/recent-dispatch`（一条 SQL，replan_log 优先 / 确认计划兜底 / 无则 null） |
