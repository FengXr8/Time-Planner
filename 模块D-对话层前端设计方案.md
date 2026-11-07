# 模块 D 对话层前端设计方案

> 版本 v1.0 · 2026-11-04 · 状态：**待确认，未动代码**
> 输入依据：`time-planner-web/prototype-module-d.html`（视觉原型）、`模块D-对话壳B1-实现方案.md` v1.4（后端契约）、现有前端工程（Vue 3.5 + Element Plus 2.9 + Pinia + vue-router 4 + axios，`src/utils/request.js` 统一 `{code,message,data}` 拆包）
> 本文只给**实现规格 + 代码骨架**，完整业务代码由本人按此落地（沿用项目分工口径）。

---

## 0. 结论摘要（8 条关键决策）

| # | 决策 | 理由 |
|---|---|---|
| 1 | **富控件采用"服务端声明 + 前端渲染"（SDUI）**，前端不解析回复文本 | B1 是"严格模板"口径：LLM 只做理解，回复全部出自 `StageTexts`；chips/科目/日期卡片若靠解析文本，模板一改前端就崩 |
| 2 | 契约**渐进落地**：服务端未下发 `view` 时，前端按 `stage` 走本地兜底表 | 后端尚未开工，前端可先行（mock 即可跑通全流程），后端补齐后零改动切换 |
| 3 | 控件区渲染在**消息流末尾**，不挂在历史气泡里 | 消息"只追加不改写"：控件是"当前阶段的输入区"，阶段前进即消失，刷新后由 `stage` 重建 |
| 4 | 确认型动作（点 chip 确定）**不插入 USER 气泡**，由服务端 agent 话术回声承接 | `confirm` 不计轮数、不产生 USER 消息；前端插本地气泡会在刷新后消失，造成历史不一致 |
| 5 | 页面自持生成态：`GENERATING` → 内嵌轮询卡；`DRAFT` → 内嵌 `PlanPreviewStep`；`CONFIRMED` → 跳列表 | 复用既有 `GeneratingPanel` / `PlanPreviewStep` / `DispatchResult`，不重写预览编辑 |
| 6 | `request.js` 增加 **`silent` 静默开关**（1 处接入点，向后兼容） | 409 是正常业务分支（CAS 冲突），不能被拦截器弹"网络异常" |
| 7 | `expectVersion` 用**会话表 `version`**，不是 `slots._v` | 前者是乐观锁，后者是 slots schema 版本，语义不同必须写死 |
| 8 | 所有界面固定文案集中在 `views/plan/chat/chatText.js` | 与"严格模板"口径划清边界：对话内容 100% 来自服务端，界面标签 100% 来自本文件 |

---

## 1. 页面与信息架构

### 1.1 路由与入口

```js
// router/index.js —— 挂在 MainLayout 下，与 /study-plan 平级
{
  path: 'plan-chat',
  name: 'plan-chat',
  component: () => import('../views/plan/PlanChatView.vue'),
  meta: { title: '智能创建', icon: 'ChatDotRound', permission: 'plan:create' }
}
```

- 权限码复用 `plan:create`（不新增，与后端 `@PreAuthorize` 一致）。
- `MainLayout.vue`：`TITLE_MAP` 增 `'/plan-chat': '智能创建'`；菜单**不新增一级项**，避免与"学习计划"重复——入口放在 `StudyPlanView` 列表页头部：

```
[✦ 和智能体一起制定]  ← 主按钮，router.push('/plan-chat')
[新建计划（表单）]     ← 次按钮，保留降级通道
```

- 会话恢复锚点：`/plan-chat?sid=12`。`sid` 不是凭证（后端按 `user_id` 校验、跨用户 404），可入 URL；同时写 `localStorage['tp_chat_sid']`，从菜单直接进入时尝试恢复，失败（404/CLOSED）则新建。

### 1.2 页面骨架

原型是 `grid-template-columns: minmax(500px,1fr) 280px`：左侧对话卡（head + 消息流 + 输入区），右侧两栏面板（进度 + 槽位）。映射到实际工程时**去掉原型里的假壳**（`.side` 导航、`.top` 顶栏由 `MainLayout` 提供），只保留：

```
PlanChatView
├─ .chat-page-head     ← h1 + 副标题 + 右侧「● 对话已保存 / 生成中」badge
└─ .chat-grid
   ├─ ChatPanel（左，flex:1）
   │  ├─ .chat-head    「✦ 学习规划助手」+ 新建对话 / 结束对话
   │  ├─ ChatMessageList（flex:1，滚动容器）
   │  ├─ StageControl（末尾控件区，见 §3）
   │  └─ ChatComposer（输入区）
   └─ ChatProgressPanel（右，280px；≤900px 隐藏）
```

响应式沿用原型：`@media (max-width: 900px)` 时右栏 `display:none`，对话卡高度 `calc(100vh - 160px)`。**注意**：进度面板在小屏隐藏后，槽位信息不可见——补一个"查看进度"抽屉按钮（`el-drawer`），复用同一面板组件。

### 1.3 视觉令牌（原型提取 → 落地方式）

| 语义 | 原型值 | 落地 |
|---|---|---|
| 页面底色 | `#f4f6f8` | `.chat-page` 局部背景（不用 EP 默认 `#f5f7fa`，避免整页跳色） |
| 主色（按钮/选中/进度） | `#438bd5`、`#3985d6` | 页面根节点声明 `--pc-primary` 等局部变量，**不改全局 `--el-color-primary`** |
| 正文色 / 次要色 / 弱提示 | `#263445` / `#8a96a6` / `#a0a9b5` | 同上 |
| 卡片 | `#fff` + `1px #e8edf2` + `radius 12px` + `0 4px 16px #27384a08` | `.chat-card` 公共类 |
| Agent 气泡 | `#f5f7fa`，`radius 4px 12px 12px` | 保持 |
| 用户气泡 | `#428bd5`，白字，`radius 12px 4px 12px 12px` | `#428bd5` 对白字对比度 ≈ 3.4:1，**建议提到 `#3a7dc4`**（≈4.6:1）以达 AA |
| chips | `#fff` + `1px #dce4ed`，选中 `#f0f7ff` + `#438bd5` | 用 `el-check-tag` 风格自绘，不用 `el-radio-button`（间距不符合原型） |
| 字体 | `14px 'Microsoft YaHei'` | 沿用全局 `body` 字体栈，不另设 |

> 工程口径：**页内用局部 CSS 变量 + scoped style**，不动 `styles/index.css`，避免影响时间记录/清单等既有页面的观感（红线：不扩散改动）。

---

## 2. 组件设计

### 2.1 组件树与数据流

```
PlanChatView（容器：会话编排 / 路由分发 / 错误兜底）
├─ ChatMessageList      props: messages, pending        纯展示 + 自动滚动
├─ StageControl         props: view, slots, stage, busy、emits: confirm/send
│  ├─ ChipChoice        control=CHIPS | CHOICE_LIST
│  ├─ SubjectEditor     control=SUBJECT_EDITOR
│  ├─ DateConfirm       control=DATE_PICKER（含 pendingConfirm 卡片）
│  ├─ HoursInput        control=NUMBER
│  ├─ MaterialInput     control=TEXTAREA
│  └─ SummaryReview     control=SUMMARY
├─ ChatComposer         props: mode, placeholder, disabled, maxLength、emits: send
└─ ChatProgressPanel    props: stage, slots, degraded、emits: toForm/close
```

**单一数据源**：`useChatSession()`（composable，无 DOM 依赖）持有 `snapshot`。子组件全部 props 下发、emits 上报，**不各自持有业务状态**，这样 `applySnapshot` 可被 `node --test` 单测覆盖（见 §10）。

### 2.2 文件清单

| 类型 | 文件 | 行数量级 | 说明 |
|---|---|---|---|
| 新增 | `views/plan/PlanChatView.vue` | ~300 | 容器与编排 |
| 新增 | `views/plan/chat/ChatMessageList.vue` | ~120 | 气泡流、时间分隔、只读卡片回显 |
| 新增 | `views/plan/chat/StageControl.vue` | ~220 | 控件分发 + 6 个子控件 |
| 新增 | `views/plan/chat/ChatComposer.vue` | ~90 | 输入区（模式化） |
| 新增 | `views/plan/chat/ChatProgressPanel.vue` | ~120 | 进度 + 槽位 + 转表单 |
| 新增 | `views/plan/chat/useChatSession.js` | ~260 | 快照/CAS/409/轮询/幂等 |
| 新增 | `views/plan/chat/chatText.js` | ~60 | 界面固定文案 + 阶段兜底表 |
| 新增 | `api/planChat.js` | ~35 | 6 端点封装 |
| 接入 | `router/index.js` | +8 | 路由 |
| 接入 | `layouts/MainLayout.vue` | +1 | `TITLE_MAP` |
| 接入 | `views/StudyPlanView.vue` | +6 | 入口按钮 |
| 接入 | `utils/request.js` | +6 | `silent` 静默 |
| 接入 | `views/plan/GeneratingPanel.vue` | +3 | `retryText` prop（见 §5.6） |

> 与《B1 实现方案》§6"纯新增 2 文件"的偏差：原口径是"能跑就行"的最小实现（单文件 600+ 行的巨石组件）。按原型这套交互（6 类控件 × 10 阶段 + 三种异常态），单文件会失控。**建议按上表拆**，仍在"纯新增"边界内；如坚持 2 文件，把 `chat/*` 全部内联进 `PlanChatView.vue` 即可，逻辑不变。

### 2.3 各组件契约

```js
// ChatMessageList.vue
props: {
  messages: Array,     // [{ id, role:'USER'|'AGENT', content, stage, meta, createdAt }]
  pending: Boolean     // 请求在途：末尾渲染"正在整理…"骨架气泡
}
// 行为：新消息 → 若用户已在底部则 scrollToBottom({behavior:'smooth'})；
//       若用户上滚过 → 显示「有新消息 ↓」浮标，点击回到底部

// StageControl.vue
props: { view: Object|null, slots: Object, stage: String, busy: Boolean, pendingConfirm: Object|null }
emits: ['confirm', { opKind, payload }], ['send', text]
// 说明：view 为 null 时用 chatText.js 的 FALLBACK_VIEW[stage]

// ChatComposer.vue
props: { mode:'TEXT'|'LOCKED'|'HIDDEN', placeholder: String, maxLength: Number, disabled: Boolean }
emits: ['send', text]
// mode=LOCKED：只读提示条（如"已达 30 轮，请用上面的选项继续"）
// mode=HIDDEN：SUMMARY/GENERATING 阶段完全隐藏自由输入（避免与"确认生成"抢语义）
```

---

## 3. 服务端驱动控件协议（SDUI）

### 3.1 为什么必须这么设计

B1 的核心口径是"**LLM 只做理解，用户可见回复全部出自固定模板**"。这意味着：

- 回复文本是**受控字符串**，格式稳定但不含结构化信息（`title` 从哪来？科目有几个？日期解析成什么了？）；
- 槽位收集必须靠**确定性控件**完成（chip 点击、多选框、日期选择器），这些控件的**选项集**（4 类目标、科目候选、四档基础）是业务知识，属后端；
- 若前端硬编码选项 → 与 `StageTexts` 模板双写，改一处漏一处，答辩演示时两边对不上。

所以定为：**后端在每轮响应里下发 `view`（声明式控件描述），前端只认 `control` 枚举**。

### 3.2 `view` 契约（提案，需后端确认）

```json
"view": {
  "control": "CHIPS",
  "prompt": null,
  "placeholder": "也可以直接输入，如“考研，华南师范大学学科教学数学”",
  "maxLength": 2000,
  "options": [
    { "label": "升学考试",   "value": "升学考试", "hint": "考研 / 保研 / 专升本" },
    { "label": "考公 / 考研", "value": "考公考研" },
    { "label": "资格证书",   "value": "资格证书" },
    { "label": "其他学习目标", "value": "其他" }
  ],
  "multi": false,
  "allowSkip": false
}
```

`control` 枚举（前端支持集，**闭集**，后端不得下发未知值，前端遇到未知值降级为 `NONE`）：

| control | 渲染 | 提交通道 |
|---|---|---|
| `CHIPS` | 单选/多选 chip（`multi`） | `confirm` |
| `CHOICE_LIST` | 带说明的竖排单选（如四档基础水平） | `confirm` |
| `SUBJECT_EDITOR` | 可增删改标签列表 + "＋ 添加科目" | `confirm` |
| `DATE_PICKER` | 日期选择器 + 文本双通道；解析成功后渲染"确认日期"卡片 | `confirm` / `messages` |
| `NUMBER` | 数字输入 + 单位（`/周`）+ 快选 chips（8 / 14 / 21） | `confirm` / `messages` |
| `TEXTAREA` | 多行粘贴（≤5000）+ 字数计数 + "跳过" | `confirm` |
| `SUMMARY` | 槽位总览 + 缺失清单 + 逐项"修改" | `confirm`（改项）/ `generate`（生成） |
| `NONE` | 无控件，纯文本 | `messages` |

### 3.3 stage → control 兜底表（`chatText.js`）

后端未下发 `view` 时按此渲染（也可作为"契约回归"的比对基线）：

| stage | control | 备注 |
|---|---|---|
| `GOAL_TYPE` | `CHIPS` | 4 项，单选 |
| `GOAL_DETAIL` | `NONE` | 自由文本 |
| `SUBJECT_INFER` | `NONE` + busy 骨架 | 等 LLM① 返回，输入框禁用 |
| `SUBJECT_CONFIRM` | `SUBJECT_EDITOR` | 初值取 `slots.subjects` |
| `DEADLINE` | `DATE_PICKER` | `pendingConfirm` 非空时渲染确认卡 |
| `HABIT` | `NUMBER` | 单位 `/周`，0.5~70 |
| `ASSESS` | `CHOICE_LIST` | 四档：ZERO/BASIC/INTERMEDIATE/ADVANCED |
| `MATERIAL` | `TEXTAREA` | `allowSkip: true` |
| `SUMMARY_CONFIRM` | `SUMMARY` | 缺失清单来自前端 `validateRequiredSlots` 的同构实现 |
| `GENERATING` | `NONE`（composer HIDDEN） | 交给生成卡 |

> 前端需**镜像一份必填校验**（`goalType ∧ title ∧ subjects≥1 ∧ deadline ∧ weeklyHours ∧ baseLevel`），仅用于 SUMMARY 的"还差什么"高亮与按钮置灰；**提交时仍以服务端 400 为准**（不信任客户端）。

### 3.4 历史只读回显

消息 `meta` 约定（后端写入，前端只读）：

```json
{ "control": "CHIPS", "display": "升学考试" }
{ "control": "DATE_PICKER", "display": "2027年12月20日" }
{ "control": "SUBJECT_EDITOR", "display": "政治 / 英语（二）/ 333 教育综合 / 数学专业课" }
```

- 有 `meta.display` → 气泡内渲染**只读态** chip / 卡片（`disabled`、灰底），让用户回看"我当时选了什么"；
- 无 `meta` → 仅纯文本（安全降级）；
- **不重放可交互控件**（历史里的旧选项点了没有意义，会误导成"能改历史决定"）。

---

## 4. 状态与数据流

### 4.1 快照模型（唯一真相源）

```js
const snapshot = reactive({
  sessionId: null,
  stage: 'IDLE',
  status: 'OPEN',        // OPEN | GENERATING | CLOSED
  slots: { _v: 1 },
  msgCount: 0,
  version: 0,            // ← 会话乐观锁，confirm 的 expectVersion 取这里
  degraded: 0,
  planId: null,
  planStatus: null,      // 联查 study_plan，权威生成状态
  view: null,            // §3.2
  pendingConfirm: null,  // { kind:'DEADLINE', value, display }
  messages: []
})
```

派生状态（computed，不额外存）：

```js
const locked   = status === 'CLOSED' || stage === 'GENERATING'
const canType  = !locked && msgCount < 30 && status === 'OPEN'
const step     = STAGE_TO_STEP[stage]            // 1..7，GENERATING → 7
const missing  = REQUIRED.filter(k => isEmpty(slots[k]))
const genState = routeByPlanStatus(status, planStatus)  // see 4.5
```

### 4.2 初始化 / 恢复

```
进入 /plan-chat
├─ 有 ?sid 或 localStorage.sid ─→ GET /plan-chat/sessions/{id}
│   ├─ 404（已删/跨用户）→ 清 localStorage → 新建
│   ├─ status=CLOSED    → 只读态：消息全渲染 + composer HIDDEN + 顶部「本次对话已结束」条
│   └─ 200 → 渲染快照 → 按 planStatus 路由（§4.5）
└─ 无 → POST /plan-chat/sessions
    ├─ 201 → 第一问 + view → 写 localStorage.sid
    └─ 409（OPEN 会话已达 3 个）→ 弹「继续上次对话 / 先结束一个」选择框，列出 3 个会话
```

> "OPEN≤3" 的 409 必须有**可操作的出路**，否则用户被自己卡住：弹层列出未结束会话（标题 + 进度 `第 N 步/7`），点击即恢复，并提供"结束"按钮（DELETE）。

### 4.3 发送流程（乐观 + 幂等）

```
onSend(text)
├─ 前置：!canType → return；busy → return（按钮 disabled 双保险）
├─ clientMsgId 复用策略：pending 期间保留同一个 UUID；成功后清空
│    → 网络重试/用户重复点"发送"命中服务端幂等键，返回同一轮原始回复
├─ 本地乐观插入 { id:`tmp-${uuid}`, role:'USER', content:text, _pending:true }
├─ POST messages { content, clientMsgId }         timeout: 30000
│   ├─ 200 → applySnapshot(data)  ← 以服务端快照为准整体重绘（本地 tmp 消息被真实消息替换）
│   ├─ 409 → 先 GET 重绘，再判断：阶段/槽位已前进 → 视为"已生效"静默继续；
│   │        否则 ElMessage.warning('上一轮还在处理，已为你刷新')
│   ├─ 400 → 展示服务端 message（如"日期无法识别，请填 2027-12-20 这样的具体日期"）
│   └─ timeout → 消息保留在流里，标红 + "重发"按钮（用同一 clientMsgId）
└─ finally: busy=false, 滚动到底
```

**关键**：`applySnapshot(data)` 是**整体替换**，不是增量合并——后端在幂等命中路径也会返回完整快照（《B1》§4.2-②），这是唯一能保证多标签页/重发不乱序的做法。

### 4.4 confirm 流程（CAS + "冲突但已生效"）

```
onConfirm({ opKind, payload })
├─ busy=true（按钮 loading，防双击）
├─ POST confirm { opKind, payload, expectVersion: snapshot.version }
│   ├─ 200 → applySnapshot
│   ├─ 409 → GET session → applySnapshot → 判定：
│   │        slot 值 === 本次目标值 && stage 已前进 → 静默（不提示，用户看到的就是结果）
│   │        否则 → ElMessage.warning('操作未生效，请重试')
│   └─ 其它 → 提示
└─ finally: busy=false
```

`opKind` 枚举（**提案，需后端对齐，见 §7-C1**）：

| opKind | payload | 用于 stage | 语义 |
|---|---|---|---|
| `SET_GOAL_TYPE` | `{ goalType, goalTypeLabel }` | GOAL_TYPE | 4 类映射 EXAM/SKILL，label 存展示值 |
| `SET_TITLE` | `{ title }` | GOAL_DETAIL / SUMMARY | ≤100 字 |
| `SET_SUBJECTS` | `{ subjects: [] }` | SUBJECT_CONFIRM | 1~N，单项 ≤50 |
| `ACCEPT_DEADLINE` | `{}` | DEADLINE | 点确认卡，落 `pendingConfirm.value` |
| `SET_DEADLINE` | `{ deadline:'2027-12-20' }` | DEADLINE / SUMMARY | 日期选择器直选（免二次确认） |
| `SET_HOURS` | `{ weeklyHours: 10 }` | HABIT | 0.5~70 |
| `SET_BASE_LEVEL` | `{ baseLevel:'BASIC' }` | ASSESS | 四档枚举 |
| `SET_MATERIAL` | `{ referenceMaterial }` | MATERIAL | ≤5000 |
| `SKIP_MATERIAL` | `{}` | MATERIAL | 跳过 |
| `GOTO_SLOT` | `{ field:'deadline' }` | SUMMARY_CONFIRM | 逐项"修改"回跳 |

> 双击/多标签页重复确认第二次 CAS 必失败，但**槽位赋值是幂等语义**，所以 409 后重绘即见已生效结果——这条已在《B1》§5 明确，前端只需正确实现"先重绘再判断"。

### 4.5 generate 与 planStatus 路由

```js
const routeByPlanStatus = (status, planStatus) => {
  if (status === 'GENERATING' || stage === 'GENERATING') {
    if (planStatus === 'GENERATING' || !planStatus) return 'POLLING'
    if (planStatus === 'DRAFT')       return 'PREVIEW'
    if (planStatus === 'FAILED')      return 'RETRY'
    if (['CONFIRMED','PAUSED','COMPLETED'].includes(planStatus)) return 'TO_LIST'
  }
  return 'CHAT'
}
```

- `SUMMARY` 的"确认生成" → `POST generate`（**不是** confirm），返回 `{ planId, planStatus }` → `applySnapshot` → 进 `POLLING`。
- `RETRY` → 再次 `POST generate`（服务端 `FAILED→GENERATING` 条件更新作执行令牌，前端不需要额外幂等键，双击也只会成功一次）。
- `TO_LIST` → `router.push('/study-plan')` + `ElMessage.success('该计划已在列表中')`（会话只读保留，不做 CLOSED）。

### 4.6 轮询与超时（对既有 `GeneratingPanel` 的修正）

既有 `GeneratingPanel`：`2s × 60 次 = 120s` 上限，超时 `warning + emit('back')`。但《B1》§4.3 明确**合法生成链最长约 14 分钟**（`callWithRetry` 3×90s + `parseRetry` 3 次），租约 20 分钟。120s 就判"等待超时"会误伤。

对话层的处理（不改表单通道行为）：

```
轮询 2s / 次，计数到达 60 次（120s）时不停止、不判失败，
改为 UI 降级：卡片文案 → "仍在生成中，可以先离开本页，稍后在列表查看"
        + [刷新状态] 手动按钮（立即 GET 一次）
        + 轮询周期放宽到 5s，硬上限 20min（对齐租约），到点提示"生成超时，请到列表查看"
```

参数集中在 `useChatSession.js` 顶部常量，便于按实测调整。

---

## 5. 交互规格

### 5.1 逐阶段控件与提交

| stage | 原型画面 | 控件 | 提交 | 备注 |
|---|---|---|---|---|
| `IDLE` | 第一问 4 chips | `CHIPS` | confirm | 创建会话即返回，无需用户先说话 |
| `GOAL_TYPE` | chips 选中态 | `CHIPS` | confirm `SET_GOAL_TYPE` | 也接受文本 → messages；关键词规则在后端 |
| `GOAL_DETAIL` | 用户文本气泡 | `NONE` | messages | EXAM 问"院校+专业"，SKILL 问"想学到什么程度" |
| `SUBJECT_INFER` | "正在整理科目…" | `NONE` + 骨架 | — | 8s 超时 + 重试 1 次，最坏 ~17s，必须有明确 loading |
| `SUBJECT_CONFIRM` | 科目行 + ✓ + 添加 | `SUBJECT_EDITOR` | confirm `SET_SUBJECTS` | 删除用标签 ×；空列表禁用"确认" |
| `DEADLINE` | "明年12月"/选择日期 | `DATE_PICKER` | messages / confirm | 解析结果回来带 `pendingConfirm` → 渲染确认卡 |
| `HABIT` | 数字 | `NUMBER` | confirm / messages | 快选 8/14/21 小时·周 |
| `ASSESS` | 四选项 | `CHOICE_LIST` | confirm | 四档 + hint（影响任务粒度） |
| `MATERIAL` | 粘贴目录 | `TEXTAREA` | confirm `SET_MATERIAL`/`SKIP_MATERIAL` | 走 confirm 避开 messages 的 2000 字上限 |
| `SUMMARY_CONFIRM` | 摘要 | `SUMMARY` | confirm `GOTO_SLOT` / generate | 缺失项标红 + 按钮置灰 |
| `GENERATING` | — | — | — | composer HIDDEN，展示生成卡 |

### 5.2 进度面板（原型 7 步 ↔ 后端 10 阶段）

| 步骤 | 原型标题 | 覆盖 stage | active 时的 `small` 副文案 |
|---|---|---|---|
| 1 | 目标类型 | `GOAL_TYPE` | 选择最接近的一类 |
| 2 | 目标详情 | `GOAL_DETAIL` | 描述越具体，科目建议越准 |
| 3 | 确认备考科目 | `SUBJECT_INFER` / `SUBJECT_CONFIRM` | 正在整理 / 可添加、删除或修改 |
| 4 | 考试日期与学习习惯 | `DEADLINE` / `HABIT` | 填具体日期，确认后生效 / 每周能稳定投入多少 |
| 5 | 基础水平评估 | `ASSESS` | 影响任务粒度与节奏 |
| 6 | 教材目录（可跳过） | `MATERIAL` | 粘贴考纲或目录，也可跳过 |
| 7 | 核对计划摘要 | `SUMMARY_CONFIRM` | 确认无误后生成 |

- 头部 `第 N 步 / 7`，`N = STAGE_TO_STEP[stage]`；`GENERATING` 时显示"第 7 步 / 7 已提交"。
- 进度条：`width = (doneCount + (active?0.5:0)) / 7 * 100 + '%'`。
- 步骤 `done` 判定：`STAGE_TO_STEP[current] > 该步`，同时**该步必填槽位齐全**才打 ✓（否则显示"已跳过"，如 MATERIAL 跳过 → 打 ✓ 但副文案"已跳过"）。

### 5.3 槽位面板（6 行，对应必填 6 项）

| 面板行 | 取值 | 空值展示 |
|---|---|---|
| 计划名称 | `slots.title` | `待生成` |
| 目标类型 | `slots.goalTypeLabel ?? (EXAM?'升学考试':'技能学习')` | `待选择` |
| 备考科目 | `slots.subjects.join(' / ')` | `待确认` |
| 考试日期 | `slots.deadline`（格式化为 `YYYY年M月D日`） | `待填写` |
| 每周投入 | `${weeklyHours} 小时/周` | `待填写` |
| 基础水平 | ZERO→零基础 / BASIC→入门 / INTERMEDIATE→中等 / ADVANCED→扎实 | `待填写` |

底部：`tip` 固定提示 + 两个次要动作（`切换到简化表单`、`结束本次对话`）。

### 5.4 异常态

| 状态 | UI 表现 | 出口 |
|---|---|---|
| `degraded=1` | 顶部黄条"智能理解暂时不可用，可继续用选项完成，或改用表单" | 「切换表单」→ `/study-plan` 并自动进 `create` 模式 |
| `msgCount ≥ 30` | composer → `LOCKED` 只读条；控件照常可点 | 走完剩余确定性控件 → SUMMARY |
| `status=CLOSED` | 全消息只读 + 顶部灰条；composer HIDDEN | 「新建对话」 |
| 会话上限 3 | 创建失败弹层 | 恢复旧会话 / 结束一个 |
| 断网/超时 | 消息标红 + 重发（同 `clientMsgId`）；顶部离线提示条 | 重发成功即恢复 |
| `planStatus=FAILED` | 红色结果卡「生成失败」 | 「重新生成」→ generate（复用同一计划） |

---

## 6. 与原型差异清单（需你确认）

| # | 原型 | 实际口径 | 建议 |
|---|---|---|---|
| D1 | 输入区有「＋ 添加资料」 | B1 无 PDF 上传（归 B2/W13 后） | 去掉该入口；文案改为阶段提示 + 字数计数 |
| D2 | 目标类型 4 个 chip，但槽位只有 `EXAM/SKILL` | `升学考试/考公考研 → EXAM`，`资格证书/其他 → SKILL` | 需后端在 slots 增 `goalTypeLabel`（≤20 字），否则回显只剩"应试/技能"，与用户所选不符 |
| D3 | 科目行带 ☑ + ✓ 图标 | 实为**可编辑列表**（增删改） | 渲染为「标签 + ×」+ 「＋ 添加科目」，确认后气泡内变只读 ✓ 列表（用 `meta.display`） |
| D4 | 7 步进度 | 后端 10 阶段 | 按 §5.2 合并（3/4 步各含两阶段） |
| D5 | "新建对话" | OPEN 会话上限 3、数据不删 | 点击先 `DELETE` 当前会话（二次确认）再建新 |
| D6 | "对话已保存" badge 静态 | 有真实语义 | 绑定 `version > 0 && status==='OPEN'`；生成中改显示"● 生成中"（`warning` 色） |
| D7 | 无异常态设计 | 有 degraded / 30 轮 / FAILED / CLOSED | 按 §5.4 补（原型只覆盖 happy path） |
| D8 | "⌁ 快捷建议" | 无后端能力 | 纯前端便利：点击把示例句式填入输入框（不发请求）；MATERIAL 阶段改为"粘贴示例"占位 |

---

## 7. 契约提案（需与后端对齐的 8 项）

| # | 项 | 前端需要 | 优先级 |
|---|---|---|---|
| C1 | `opKind` 枚举 | §4.4 表；后端未定则前端无法编码 confirm | **P0** |
| C2 | `view` 对象 + `control` 闭集 | §3.2；无它则富控件走兜底表，改选项要改前端 | **P0** |
| C3 | `slots.goalTypeLabel` | 回显用户选的 4 类之一（D2） | P1 |
| C4 | 消息 `meta.display` | 历史只读回显（§3.4） | P1 |
| C5 | `pendingConfirm` 字段 | 日期确认卡；现文档只在 messages 响应里提"confirm?" | **P0** |
| C6 | `messages` 响应是否**总是**返回完整快照 | 决定 `applySnapshot` 能否整体替换（若只返回增量，需改增量合并 + 消息去重） | **P0** |
| C7 | 409 响应体结构 | 约定 `HTTP 409 + {code, message, data: <同一 snapshot>}`，前端才能"重绘后再判断" | **P0** |
| C8 | `planStatus` 字段名与取值 | 与 `study_plan.status` 同名同值即可（GENERATING/DRAFT/CONFIRMED/PAUSED/COMPLETED/FAILED） | P1 |

> **并行开发方案**：前端先按 `FALLBACK_VIEW` + `chatText.js` 假数据（mock 一个 `useChatSession` 的本地状态机）跑通全流程与视觉验收；后端补 C1/C2/C5 后只改 `api/planChat.js` 的适配层（`normalizeView()`），组件层零改动。

---

## 8. 代码骨架

### 8.1 `api/planChat.js`

```js
import request from '../utils/request'

/** 创建会话：返回 sessionId + 第一问 + view */
export const createChatSession = () => request.post('/plan-chat/sessions')

/** 恢复：消息全量 + stage/slots/planId/planStatus/degraded */
export const getChatSession = id => request.get(`/plan-chat/sessions/${id}`)

/** 发一轮文本：clientMsgId 幂等；409 带快照 */
export const sendChatMessage = (id, payload) =>
  request.post(`/plan-chat/sessions/${id}/messages`, payload, { timeout: 30000, silentError: true })

/** 确定性控件提交：CAS 守卫；409 带快照 */
export const confirmChatSlot = (id, payload) =>
  request.post(`/plan-chat/sessions/${id}/confirm`, payload, { silentError: true })

/** 提交生成：返回 planId + planStatus */
export const generateChatPlan = id => request.post(`/plan-chat/sessions/${id}/generate`)

/** 关闭会话（数据不删；生成中允许） */
export const closeChatSession = id => request.delete(`/plan-chat/sessions/${id}`)
```

### 8.2 `utils/request.js` 补丁（接入点，向后兼容）

```diff
 error => {
   const status = error.response?.status
   if (status === 401) {
     ... 保持不变 ...
-  } else if (status === 403) {
+  } else if (error.config?.silentError) {
+    // 调用方自行处理（如对话层的 409 CAS 冲突需静默重绘，不能弹“网络异常”）
+  } else if (status === 403) {
```

同时响应体非 0 成功码那条也要放行 `silentError`（否则 `code!==0` 且 HTTP 200 的 400 会弹两次提示）：

```diff
-    ElMessage.error(body?.message || '请求失败')
+    if (!response.config?.silentError) ElMessage.error(body?.message || '请求失败')
```

### 8.3 `useChatSession.js` 核心骨架

```js
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  createChatSession, getChatSession, sendChatMessage,
  confirmChatSlot, generateChatPlan, closeChatSession
} from '../../../api/planChat'
import { FALLBACK_VIEW, REQUIRED_SLOTS, STAGE_TO_STEP } from './chatText'

const KEY_SID = 'tp_chat_sid'
const POLL_FAST = 2000, POLL_SLOW = 5000, POLL_FAST_TIMES = 60, POLL_DEADLINE = 20 * 60 * 1000

export function useChatSession() {
  const snap = reactive({ /* §4.1 全字段 */ })
  const busy = ref(false)
  const sending = ref(false)
  const plan = ref(null)          // DRAFT 后交给 PlanPreviewStep
  const mode = ref('CHAT')        // CHAT | POLLING | RETRY | PREVIEW | TO_LIST

  /** 整体替换（幂等/409/重发共用一条路径） */
  const applySnapshot = data => {
    Object.assign(snap, {
      sessionId: data.sessionId, stage: data.stage, status: data.status,
      slots: data.slots || { _v: 1 }, msgCount: data.msgCount ?? 0,
      version: data.version ?? 0, degraded: data.degraded ?? 0,
      planId: data.planId ?? null, planStatus: data.planStatus ?? null,
      view: data.view || FALLBACK_VIEW[data.stage] || null,
      pendingConfirm: data.pendingConfirm || null,
      messages: data.messages || snap.messages
    })
    mode.value = routeByPlanStatus(snap.status, snap.planStatus)
  }

  /** 409：先重绘，再判断是否“冲突但已生效” */
  const recoverFrom409 = async target => {
    try { applySnapshot(await getChatSession(snap.sessionId)) } catch { return false }
    const hit = target?.opKind === 'SET_SUBJECTS'
      ? JSON.stringify(snap.slots.subjects) === JSON.stringify(target.payload.subjects)
      : true   // 其余 opKind 的“已生效”判定按 §4.4：阶段已前进即视为生效
    return hit
  }

  const send = async text => { /* §4.3：乐观插入 → POST → applySnapshot / 409 / 重发 */ }
  const confirm = async ({ opKind, payload }) => { /* §4.4：CAS */ }
  const generate = async () => { /* §4.5 */ }
  const bootstrap = async () => { /* §4.2：?sid → localStorage → 新建 / 429 弹层 */ }
  const close = async () => { /* DELETE → 清 localStorage → 跳列表 */ }

  return { snap, busy, sending, plan, mode, bootstrap, send, confirm, generate, close, applySnapshot }
}

/** 纯函数，便于 node --test 单测（不依赖 DOM） */
export function routeByPlanStatus(status, planStatus) { /* §4.5 */ }
```

### 8.4 `StageControl.vue` 分发骨架

```vue
<template>
  <div v-if="v" class="stage-control">
    <ChipChoice    v-if="v.control === 'CHIPS'"          :view="v" :busy="busy" @pick="onPick" />
    <ChoiceList    v-else-if="v.control === 'CHOICE_LIST'" :view="v" :busy="busy" @pick="onPick" />
    <SubjectEditor v-else-if="v.control === 'SUBJECT_EDITOR'" :options="v.options" :model="slots.subjects"
                   :busy="busy" @submit="list => confirm({ opKind: 'SET_SUBJECTS', payload: { subjects: list } })" />
    <DateConfirm   v-else-if="v.control === 'DATE_PICKER'" :view="v" :pending="pendingConfirm" :busy="busy"
                   @text="t => emit('send', t)" @accept="confirm({ opKind: 'ACCEPT_DEADLINE', payload: {} })"
                   @pick="d => confirm({ opKind: 'SET_DEADLINE', payload: { deadline: d } })" />
    <HoursInput    v-else-if="v.control === 'NUMBER'"      :view="v" :busy="busy"
                   @value="h => confirm({ opKind: 'SET_HOURS', payload: { weeklyHours: h } })" />
    <MaterialInput v-else-if="v.control === 'TEXTAREA'"    :view="v" :busy="busy"
                   @submit="t => confirm({ opKind: 'SET_MATERIAL', payload: { referenceMaterial: t } })"
                   @skip="confirm({ opKind: 'SKIP_MATERIAL', payload: {} })" />
    <SummaryReview v-else-if="v.control === 'SUMMARY'"     :slots="slots" :missing="missing" :busy="busy"
                   @edit="f => confirm({ opKind: 'GOTO_SLOT', payload: { field: f } })"
                   @generate="$emit('generate')" />
  </div>
</template>
```

### 8.5 `PlanChatView.vue` 结构骨架

```vue
<template>
  <div class="chat-page">
    <header class="chat-page-head">
      <div>
        <h1>和智能体一起制定计划</h1>
        <p class="muted">回答几个问题，系统会整理目标并生成可编辑的学习计划。</p>
      </div>
      <span class="badge" :class="{ warn: snap.status === 'GENERATING' }">{{ badgeText }}</span>
    </header>

    <div class="chat-grid">
      <section class="chat-card chat-panel">
        <div class="chat-head">
          <b>✦ 学习规划助手</b>
          <span class="head-actions"><a @click="onNew">新建对话</a> · <a @click="onClose">结束对话</a></span>
        </div>

        <ChatMessageList :messages="snap.messages" :pending="sending" ref="listRef" />

        <StageControl v-if="mode === 'CHAT'" :view="snap.view" :slots="snap.slots" :stage="snap.stage"
                      :busy="busy" :pending-confirm="snap.pendingConfirm"
                      @confirm="confirm" @send="send" @generate="generate" />

        <ChatComposer v-if="mode === 'CHAT'" :mode="composerMode" :placeholder="placeholder"
                      :max-length="maxLength" :disabled="busy" @send="send" />
      </section>

      <ChatProgressPanel :stage="snap.stage" :slots="snap.slots" :degraded="snap.degraded"
                         @to-form="toForm" @close="onClose" />
    </div>

    <!-- 生成态：复用既有组件，retry 绑 generate（复用同一计划的 FAILED 重试） -->
    <div v-if="mode === 'POLLING' || mode === 'RETRY'" class="gen-layer">
      <GeneratingPanel :plan-id="snap.planId" retry-text="重新生成" @retry="generate" @back="toList" />
    </div>

    <!-- 生成完成：复用既有预览编辑与下发 -->
    <PlanPreviewStep v-else-if="mode === 'PREVIEW' && plan" :plan="plan" :auto-confirm="false"
                     @back="toList" @saved="toList" @dispatched="onDispatched" />
    <DispatchResult v-else-if="mode === 'DISPATCH' && plan && dispatchResult"
                    :plan="plan" :result="dispatchResult" @back="toList" />
  </div>
</template>
```

### 8.6 接入点 diff

```diff
--- router/index.js
+      {
+        path: 'plan-chat',
+        name: 'plan-chat',
+        component: () => import('../views/plan/PlanChatView.vue'),
+        meta: { title: '智能创建', icon: 'ChatDotRound', permission: 'plan:create' }
+      },

--- layouts/MainLayout.vue（TITLE_MAP）
+  '/plan-chat': '智能创建',

--- views/StudyPlanView.vue（列表模式 header）
-          <el-button type="primary" @click="mode = 'create'">新建计划</el-button>
+          <div>
+            <el-button type="primary" @click="$router.push('/plan-chat')">✦ 和智能体一起制定</el-button>
+            <el-button @click="mode = 'create'">表单创建</el-button>
+          </div>
```

> `StudyPlanView` 还需支持**降级跳转**的落点：`?mode=create` → `onMounted` 读 `route.query.mode === 'create'` 时置 `mode.value = 'create'`（+3 行）。

---

## 9. 验收清单（对应《B1》D4 阶段）

- [ ] 全新用户 → 7 步全走通 → `DRAFT` → 预览编辑 → 确认下发 → 结果页，全程无刷新丢失
- [ ] 刷新页面（`?sid` 与无 `?sid` 两种）均能正确恢复 StageControl 与进度面板
- [ ] 双击"发送"/"确认"：不产生重复消息、不产生重复计划（看 `plan_chat_message` 行数）
- [ ] 双标签页同会话：后提交一方 409 → 先重绘再判断 → **不弹错误**且结果正确
- [ ] 科目编辑后确认，气泡内只读回显与面板一致（`meta.display` 链路通）
- [ ] 日期输入"2027年12月" → 确认卡 → 点确认 → 槽位生效；输入"下个月" → 模板重问
- [ ] `MATERIAL` 粘贴 5000 字成功；5001 字被前端拦住并提示；跳过可进 SUMMARY
- [ ] 缺失槽位时 SUMMARY 标红 + "生成"置灰；补齐后可点
- [ ] `degraded=1` → 黄条 + 切表单按钮跳转并自动进表单模式
- [ ] 生成中杀掉后端进程 → 重启 → 刷新页面 → 按 `planStatus` 正确路由（不断言失败）
- [ ] `FAILED` → "重新生成" → 复用同一 `planId`，列表不新增记录
- [ ] 30 轮后 composer 锁定，确定性控件仍可用
- [ ] ≤900px 视口：右栏隐藏、抽屉可查看进度、对话卡不横向溢出
- [ ] `node --test`：`routeByPlanStatus` 全分支 + `applySnapshot` 幂等/替换语义

---

## 10. 工期（1.5 人天，含在 D4）

| 序 | 内容 | 产出 |
|---|---|---|
| 1 | `chatText.js` + `useChatSession.js` + mock 假状态机 | 无后端也能点完 7 步（0.5d） |
| 2 | `PlanChatView` + `ChatMessageList` + `ChatComposer` | 视觉对齐原型（0.4d） |
| 3 | `StageControl` 6 类控件 + `ChatProgressPanel` | 控件全部可用（0.4d） |
| 4 | API 适配 + 409/degraded/异常态 + 联调 | 真实链路（0.2d） |

---

## 11. 待你确认的 4 件事

1. **组件拆分**：按 §2.2 拆 8 文件，还是按《B1》§6 合成 2 文件？（建议拆）
2. **`opKind` 枚举**（§4.4）与 **`view` 契约**（§3.2）是否就按本文口径反推给后端？
3. **D2 目标类型**：4 类 chip 需要 `slots.goalTypeLabel`，接受给 slots 加一个非必填展示字段吗？
4. **原型差异 D1（去掉"添加资料"）、D8（快捷建议降级为填示例）** 是否接受？
