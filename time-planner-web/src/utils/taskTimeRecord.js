/** 打卡后补记时间的纯函数：预填、校验与请求体构造，便于单元测试 */

const pad = n => String(n).padStart(2, '0')
const NOTE_PREFIX = '打卡补记：'
const SOURCE_PATTERN = /^task:(\d+)$/

/** Date → HH:mm */
export function hhmm(d) {
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** 开始时间 + 分钟数，超过 23:59 截断 */
export function endAfter(start, minutes) {
  const [h, m] = start.split(':').map(Number)
  const total = Math.min(h * 60 + m + minutes, 23 * 60 + 59)
  return `${pad(Math.floor(total / 60))}:${pad(total % 60)}`
}

/** 往前推一分钟 */
function minuteBefore(time) {
  const [h, m] = time.split(':').map(Number)
  const total = Math.max(h * 60 + m - 1, 0)
  return `${pad(Math.floor(total / 60))}:${pad(total % 60)}`
}

/** 补记备注：只写内容，任务关联由 source 字段保存，总长不超过 200 */
export function buildRecordNote(content) {
  return NOTE_PREFIX + String(content || '').slice(0, 200 - NOTE_PREFIX.length)
}

/** 从时间块来源解析每日任务 ID，非补记记录返回 null */
export function parseTaskId(source) {
  const m = String(source || '').match(SOURCE_PATTERN)
  return m ? Number(m[1]) : null
}

/**
 * 打卡后的补记草稿
 * 完成时间与任务日期同一天则沿用；否则当天用当前时刻、历史日用 09:00
 * 当天补记的结束时间不晚于当前时刻
 */
export function createRecordDraft(task, categories, today, now = new Date()) {
  const completed = String(task.completedAt || '')
  const sameDay = completed.slice(0, 10) === task.taskDate
  let start = sameDay && completed.slice(11, 16)
    ? completed.slice(11, 16)
    : task.taskDate === today
      ? hhmm(now)
      : '09:00'
  let end = endAfter(start, task.estMinutes || 30)
  if (task.taskDate === today) {
    const nowTime = hhmm(now)
    if (end > nowTime) end = nowTime
    if (end <= start) start = minuteBefore(end)
  }
  return {
    categoryId: categories.length ? categories[0].id : null,
    date: task.taskDate,
    startTime: start,
    endTime: end,
    note: String(task.title || '').slice(0, 200)
  }
}

/** 已有补记时间块 → 编辑草稿（去掉备注中的「打卡补记：」前缀） */
export function createEditDraft(block) {
  const startTime = String(block.startTime || '')
  return {
    categoryId: block.categoryId,
    date: startTime.slice(0, 10),
    startTime: startTime.slice(11, 16),
    endTime: String(block.endTime || '').slice(11, 16),
    note: String(block.note || '').replace(/^打卡补记：/, '')
  }
}

/** 返回校验错误文案，合法时返回 null */
export function validateRecordForm(form, today, now = new Date()) {
  if (!form.categoryId || !form.startTime || !form.endTime) return '请填写分类与时间'
  if (form.date > today) return '补记时间不能晚于当前时间'
  if (form.endTime <= form.startTime) return '结束时间需晚于开始时间'
  if (form.date === today && form.endTime > hhmm(now)) return '补记时间不能晚于当前时间'
  return null
}

/** 模块 B 的 @JsonFormat 为 yyyy-MM-dd HH:mm，不带秒；taskId 用于建立补记关联 */
export function buildTimeBlockPayload(form, taskId = null) {
  return {
    categoryId: form.categoryId,
    startTime: `${form.date} ${form.startTime}`,
    endTime: `${form.date} ${form.endTime}`,
    note: form.note,
    taskId
  }
}
