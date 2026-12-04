# 手动计划：一键打卡 + 补记打卡入口（Trae 改动指令）

> 目标：学习计划（手动创建）里的任务打卡交互改成与「任务待办」一致——**点一下直接打卡**，任务行后面再给一个**补记打卡**入口，点开弹用户截图那个「补记时间」弹层。
> 交付形态：给 Trae 的文字版提示词（下方代码块内整段复制即可）。
> 结论先行：**后端零改动**，只改前端 `PlanDetailView.vue` 一个文件。

---

## 一、现状（已核到真实字段，别凭印象改）

| 位置 | 现状 |
|---|---|
| `PlanDetailView.vue:407-416` `onTaskClick` | 手动计划点未完成任务 → `openCheckin(t)` 弹「完成时间」窗；点已完成 → `revokeCheckin(t)` |
| `PlanDetailView.vue:188-209` | `el-dialog title="完成时间"` + `el-date-picker type="datetime"`，必须填时间才能打卡 |
| `PlanDetailView.vue:440-480` | `openCheckin` 预填 `nowStr()`；`submitCheckin` 调 `checkinPlanTask(planId, taskId, { status:'DONE', completedAt })` |
| `PlanDetailView.vue:482-500` | `revokeCheckin` 带 `ElMessageBox.confirm`，调 `{ status:'PENDING' }` |
| `PlanDetailView.vue:125-127` | 行内显示「补记于 MM-DD HH:mm」 |
| `api/plan.js:78-80` | `checkinPlanTask(id, taskId, data)` → `PUT /plans/{id}/tasks/{taskId}/checkin` |

**后端已落地且不用动**（`ManualPlanService.checkin`，163-205 行）：
- `CheckinRequest` 只有 `status` + `completedAt` 两个字段；
- `status=DONE`：`completedAt` 取请求值或服务端 `now()`，不得晚于 now；`statDate = completedAt.toLocalDate()`；
- **已 DONE 的任务再调一次 `DONE` + 新的 `completedAt` = 改补记日期**：会先逻辑删旧投影，再按新日期 `upsert`，最后 `recalcRange(min(旧,新))` 重算完成率/热力日历快照。**这正是补记要的能力，无需新接口**；
- `status=PENDING`：清空 `completed_at`、逻辑删投影、回滚重算。

**待办页现成的补记（照抄即可）**：
- 弹层：`DailyTaskView.vue:351-382`，`el-dialog class="sg-dialog" width="420px"` + `el-form label-width="72px"`，字段＝任务(只读) / 分类(select) / 日期(文本) / 时间(两个 `el-time-picker`，HH:mm，「至」) / 备注(maxlength 200) / 取消 / 保存；
- 逻辑：`DailyTaskView.vue:725-773`，`recordForm = { categoryId, date, startTime, endTime, note }`；
- 纯函数：`utils/taskTimeRecord.js` 的 `validateRecordForm` / `buildTimeBlockPayload` / `buildRecordNote` / `createEditDraft` / `parseTaskId`；
- 接口：`api/category.js` 的 `listCategories()`；`api/timeBlock.js` 的 `listTimeBlocks(date)` / `createTimeBlock(payload)` / `updateTimeBlock(id, payload)`；
- 行内入口参考：`views/daily/TaskCardList.vue:72-83` 的 `icon-btn` + 「补记时间 / 编辑补记」；
- 时间块关联约定：`source = 'task:<daily_task.id>'`，`note = '打卡补记：' + 内容`。

**数据模型硬约束**：`daily_task` 表（`schema_module_c.sql:11-29`）**没有** `category_id / note / start_time / end_time` 列；手动计划打卡投影（`ManualPlanProjectionMapper.upsert`）只写 `user_id, task_date, title, source='MANUAL_PLAN', plan_task_id, est_minutes, priority, status='DONE', completed_at, sort_order, deleted`。所以截图里的「分类 / 结束时间 / 备注」**只能落到模块 B 的 `time_block` 表**，不能塞进投影。

**投影 id 怎么拿（零后端改动的关键）**：`DailyTaskVO` 有 `id` / `planTaskId` / `source`；用 `api/dailyTask.js` 的 `listDailyTasks(date)` 按日期查，过滤 `source === 'MANUAL_PLAN' && planTaskId === t.id`，取它的 `id` 就是时间块要的 `taskId`。

---

## 二、口径裁决（写进提示词，别让 Trae 自己猜）

1. **点击＝直接打卡**，不再弹「完成时间」窗。`completedAt` 不传，服务端取 `now()`，归属日＝今天。
2. **撤销保留确认弹窗**（会回滚完成率与热力日历，直接切风险高），接口不变。
3. **补记入口只在 `isManual && isDone(t)` 时出现**（对齐待办页「只有 DONE 才有补记菜单」），AI 计划不出现。
4. **截图里「日期」是只读文本，这里必须改成可编辑 `el-date-picker`（可补到过去、禁选未来）**——这是唯一必要的 UI 偏离。理由：上一轮已定「完成率与热力日历的归属日取决于打卡当天或补记的时间」，日期只读就改不了归属日。
5. **保存做两件事**：① 用「日期 + 开始时间」重调打卡接口改 `completedAt`（改归属日 + 重算快照，**这是完成率口径，必做**）；② 用「分类 / 结束时间 / 备注」写模块 B 时间块（这才是「与任务待办一致」）。**先 ① 后 ②**。
6. 草稿**不能直接用 `createRecordDraft`**（它把 `date` 写死今天），要基于 `t.completedAt` 生成。

---

## 三、给 Trae 的提示词（整段复制）

```text
【任务】把「手动创建的学习计划」详情页的任务打卡交互，改成与「任务待办」页一致：
点任务直接打卡（不再弹完成时间窗），已打卡任务行尾提供「补记打卡」入口，弹窗按我给的截图（补记时间：任务/分类/日期/时间起止/备注/取消/保存）。

【只改一个文件】src/views/plan/PlanDetailView.vue
后端 Java 一个字都不许改，接口全部复用现成的。

【现状 · 先读再改】
- onTaskClick(t)（约 407 行）：isManual 时未完成任务走 openCheckin(t) 弹「完成时间」窗，已完成任务走 revokeCheckin(t)。
- 模板 188-209 行有 el-dialog title="完成时间" + el-date-picker type="datetime"；440-480 行有 openCheckin / submitCheckin；482-500 行有 revokeCheckin。
- 行内 125-127 行有「补记于 {{ fmtDateTime(t.completedAt) }}」。
- 现成接口：api/plan.js 的 checkinPlanTask(planId, taskId, data) → PUT /plans/{planId}/tasks/{taskId}/checkin，data = { status:'DONE'|'PENDING', completedAt?:'yyyy-MM-dd HH:mm:ss' }。
  后端 ManualPlanService.checkin 已支持「已 DONE 的任务再传 DONE + 新 completedAt」= 改补记日期：自动逻辑删旧投影、按新日期 upsert、recalcRange 重算完成率与热力日历。所以改补记日期不要新接口、不要改后端。

【改动 1 · 一键打卡】
1. onTaskClick(t) 里 isManual 分支改成：
   - isDone(t) → 调用现有 revokeCheckin(t)（保留 ElMessageBox.confirm 撤销确认，不要删）；
   - 否则 → 直接 async 调 checkinPlanTask(props.planId, t.id, { status: 'DONE' })，不传 completedAt（服务端取 now）。
     加一个 per-task 的 loading（用 reactive Set 存 taskId，防止连点重复提交），成功后 ElMessage.success('已打卡') → await load() → emit('updated')；失败由请求拦截器提示。
2. 删除「完成时间」弹窗相关的一切：模板 188-209 的 el-dialog、openCheckin、submitCheckin、checkinDialog / checkinTime / checkinSaving / isFutureDay 里只被它们用到的部分、样式里 .pd-checkin-task（若无他用）。nowStr / fmtDateTime 保留给展示用。
3. 非 isManual 的 AI 计划分支（goDaily、右侧栏、时间线）一个字不动。

【改动 2 · 行尾补记入口】
1. 在 .pd-task 行内、.pd-task-title 之后加一个按钮：
   v-if="isManual && isDone(t)"，@click.stop="openRecord(t)"，
   用 TaskCardList.vue 那种 .icon-btn 或小号 .sg-btn.ghost，图标 <SgIcon name="clock" :size="15" />，
   文案「补记」（已有补记记录时可显示「编辑补记」）。
2. 未打卡任务、AI 生成计划都不显示这个按钮。
3. .pd-task 整行仍有 @click="onTaskClick(t)"，补记按钮必须 .stop，不能触发撤销打卡。

【改动 3 · 补记弹层（照抄待办页，1:1 对齐截图）】
1. 新增 el-dialog v-model="recordDialog" class="sg-dialog" append-to-body :title="editingBlockId ? '编辑补记时间' : '补记时间'" width="420px"。
2. 内部 el-form label-width="72px"，字段顺序与截图一致：
   - 任务：只读文本 {{ recordTask?.title }}（用 .record-task 样式，抄 DailyTaskView.vue:360）
   - 分类：el-select v-model="recordForm.categoryId"，选项来自 listCategories()（api/category.js），首次打开时加载并缓存
   - 日期：【注意，这里和截图/待办页不同】改成可编辑 el-date-picker type="date" value-format="YYYY-MM-DD" :disabled-date="isFutureDay" :clearable="false"，
     因为补记必须能选过去某天（归属日决定完成率与热力日历）。截图里是只读文本，不要照抄成只读。
   - 时间：两个 el-time-picker，format="HH:mm" value-format="HH:mm"，中间「至」，宽 44%（抄 DailyTaskView.vue:367-371）
   - 备注：el-input v-model="recordForm.note" maxlength="200"，默认填任务标题
3. footer：<button class="sg-btn ghost">取消</button> + <button class="sg-btn" :disabled="recordSaving">保存</button>。

【改动 4 · 弹层数据与保存（核心，别写错顺序）】
新增响应式：recordDialog / recordSaving / recordTask / recordForm = reactive({ categoryId, date, startTime, endTime, note }) / editingBlockId / categories。
import 复用（只读复用，不许改这些文件）：
  api/dailyTask.js      → listDailyTasks
  api/category.js       → listCategories
  api/timeBlock.js      → listTimeBlocks / createTimeBlock / updateTimeBlock
  utils/taskTimeRecord.js → validateRecordForm / buildTimeBlockPayload / buildRecordNote / createEditDraft / parseTaskId / endAfter

openRecord(t)：
  1. recordTask = t；加载 listCategories() 并缓存。
  2. 生成草稿【不要用 createRecordDraft，它把 date 写死今天】：
     date      = t.completedAt 的日期部分（'yyyy-MM-dd'，没有则今天）
     startTime = t.completedAt 的 HH:mm（没有则当前 HH:mm）
     endTime   = endAfter(startTime, t.estMinutes || 30)；若 date 是今天且 endTime 晚于当前时刻，截断到当前时刻；若 end <= start 则 start 往前挪一分钟
     note      = t.title
     categoryId = categories[0]?.id ?? null
  3. 查已有补记：先 listDailyTasks(date) 找到 source==='MANUAL_PLAN' && planTaskId === t.id 的那条，取它的 id 作为 projectionId；
     再 listTimeBlocks(date) 找 parseTaskId(b.source) === projectionId 的 block；
     命中则 Object.assign(recordForm, createEditDraft(block)) 且 editingBlockId = block.id，否则 editingBlockId = null。
     查不到 projectionId 时按「无已有补记」处理，不要报错阻断。
  4. recordDialog = true。

submitRecord()：
  1. const err = validateRecordForm(recordForm, todayStr())；有错 ElMessage.warning(err) 并 return。
     （该函数已保证 date 不晚于今天、endTime > startTime、当天 endTime 不晚于当前时刻，正好和后端校验一致）
  2. ① 先改打卡归属日/时刻：
       completedAt = `${recordForm.date} ${recordForm.startTime}:00`
       await checkinPlanTask(props.planId, recordTask.id, { status: 'DONE', completedAt })
     这一步会移动 MANUAL_PLAN 投影并重算完成率/热力日历，是必做项。
  3. ② 再写时间块（与待办页一致）：
       用改动后的 recordForm.date 重新 listDailyTasks(date)，过滤 source==='MANUAL_PLAN' && planTaskId === recordTask.id 取 id 作为 taskId；
       payload = buildTimeBlockPayload(recordForm, taskId)；payload.note = buildRecordNote(recordForm.note.trim() || recordTask.title)；
       editingBlockId ? await updateTimeBlock(editingBlockId, payload) : await createTimeBlock(payload)
     【绝对不许把 planTask.id 当 taskId 传】时间块的 source 约定是 'task:<daily_task.id>'，传 plan_task.id 会让待办页 parseTaskId 匹配不上并污染数据。
     必须先做 ① 再做 ②，否则补记改到新日期时按旧日期查不到投影。
  4. 顺序容错：① 成功、② 失败时，提示「打卡时间已更新，时间记录保存失败，可重新打开补记重试」，不要回滚 ①（checkin 幂等，重试安全）。
  5. 全部成功后：recordDialog = false；await load()；emit('updated')；ElMessage.success(编辑 ? '已更新补记时间' : '已补记')。
  6. finally 里 recordSaving = false。

【改动 5 · 展示】
保留行内「补记于 {{ fmtDateTime(t.completedAt) }}」。若该任务已有补记时间块，可在后面加一个小标记「已补记」（非必须，别为此额外发请求，复用 openRecord 时的查询结果缓存即可）。

【不许动 · 红线】
- 所有后端 Java 文件（ManualPlanService / CheckinRequest / ManualPlanController / ManualPlanProjectionMapper 等）、DDL、router/index.js、api/plan.js、认证与 RBAC 相关文件。
- !isManual 的 AI 表单生成 / AI 对话生成路径：goDaily、右侧「接下来」「本周计划」、完整排期时间线，行为必须完全不变。
- revokeCheckin 的确认弹窗与 { status:'PENDING' } 调用契约。
- DailyTaskView.vue、views/daily/TaskCardList.vue、utils/taskTimeRecord.js、api/timeBlock.js、api/category.js、api/dailyTask.js：只读复用，不许修改（尤其别改 MANUAL_PLAN 在待办页的只读保护）。
- daily_task 的 source='MANUAL_PLAN' 取值、uk_plan_task_date 的 ON DUPLICATE KEY 复活逻辑。
- 拾光笔记风格：用现成 .sg-card / .sg-btn / .sg-dialog / SgIcon，别引入新组件库或新配色。

【验收自查 · 逐条过】
 1 CONFIRMED 的手动计划，点未完成任务的勾选框/整行 → 立即变 DONE、无弹窗、提示「已打卡」；刷新后仍是 DONE。
 2 点已完成任务 → 出撤销确认 → 确认后变 PENDING，当日完成率与热力日历回落。
 3 已完成任务行尾出现「补记」按钮；未完成任务、AI 计划都不出现；点补记按钮不会误触发撤销打卡。
 4 补记弹层字段、顺序、sg-dialog 样式与截图一致；日期可编辑、可选过去任意日、未来日期禁选。
 5 保存后：计划页「补记于」更新；待办页该日期出现这条 MANUAL_PLAN 只读任务；当日完成率与热力日历按新日期重算；时间块里能看到「打卡补记：…」。
 6 同一任务再次打开 → 预填已有值、标题变「编辑补记时间」、保存走 updateTimeBlock，不产生重复时间块。
 7 把补记日期改到过去某天 → 旧日期投影消失、新日期出现，两天的完成率都正确（后端 recalcRange 会连带重算之后的 streak，属既有语义）。
 8 校验：补记时间不能晚于当前时刻、结束时间需晚于开始时间、分类必填；后端也拒 completedAt > now，前后端表现一致。
 9 分类/备注/结束时间只写 time_block，不许试图写进 daily_task 投影（表里没这些列）。
10 AI 生成计划（表单 / 对话）回归：详情、预览、下发、打卡全链路行为与改动前一致。

改完只提交 src/views/plan/PlanDetailView.vue 这一个文件，别顺手格式化别的文件。
```

---

## 四、风险与边界

| 风险 | 说明 / 处理 |
|---|---|
| 双接口非事务 | ① 打卡成功、② 时间块失败时会出现「归属日改了但时间记录没记」。提示词里已给容错文案；`checkin` 幂等，重试安全。毕设演示够用，prod 建议合并成一个后端事务接口。 |
| 两次 `listDailyTasks` | 改补记日期时，② 必须用**改动后**的日期查投影；顺序写反会查不到。提示词里已明确。 |
| 截图里日期是只读 | 待办页的补记日期恒为今天（`<span>`），只写时间块、不影响完成率。本需求按上一轮口径必须能改到过去，所以日期改成可编辑——这是**唯一有意的 UI 偏离**，别被 Trae「照抄」回去。 |
| 「一致」是交互一致，不是数据模型一致 | 待办页补记＝只记时间块；手动计划补记＝改打卡归属日（影响完成率/热力日历）+ 记时间块。后者是上一轮明确要求的，Trae 别按待办页把 ① 省掉。 |
| 前端只读保护 | `MANUAL_PLAN` 投影在待办页的只读只挡 UI，绕过前端直接调 API 仍可改；本次不碰后端拦截，沿用既有边界。 |
