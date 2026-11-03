/**
 * 打卡月历共用工具（月历网格 / 按计划逐行 两个视图同一套状态口径）
 * 口径与 CheckinStatService 一致：SKIPPED 计入分母、不计入分子
 */

export const pad = n => String(n).padStart(2, '0')

export const fmtDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`

export const todayStr = () => fmtDate(new Date())

/** 月历任务标签状态：DONE 绿 / 未来已排 虚线 / SKIPPED 灰划线 / 其余橙 */
export function tagClass(task, dateStr, today) {
  if (task.status === 'DONE') return 't-done'
  if (dateStr > today) return 't-future'
  if (task.status === 'SKIPPED') return 't-skip'
  return 't-todo'
}

/** 逐行格子状态：全 DONE 绿 / 有未完成（今天或过去）橙 / 未来已排 空心 / 无任务 空 */
export function cellState(tasks, dateStr, today) {
  if (!tasks || !tasks.length) return 'none'
  if (tasks.every(t => t.status === 'DONE')) return 'done'
  if (dateStr > today) return 'future'
  return 'todo'
}

/** 周一开头的 42 格月历骨架（含上月尾 / 下月头置灰格） */
export function buildMonthCells(month) {
  const y = +month.slice(0, 4)
  const m = +month.slice(5, 7)
  const first = new Date(y, m - 1, 1)
  const offset = (first.getDay() + 6) % 7
  const cells = []
  for (let i = 0; i < 42; i++) {
    const d = new Date(y, m - 1, 1 - offset + i)
    cells.push({ date: fmtDate(d), num: d.getDate(), inMonth: d.getMonth() === m - 1 })
  }
  return cells
}

export const daysInMonth = month => new Date(+month.slice(0, 4), +month.slice(5, 7), 0).getDate()

/** 计划状态中文（逐行视图行头） */
export const PLAN_STATUS_TEXT = {
  CONFIRMED: '进行中',
  PAUSED: '已暂停',
  COMPLETED: '已完成',
  DRAFT: '草稿',
  GENERATING: '生成中',
  FAILED: '生成失败'
}

/** 任务标题截断（超 6 字 + …，完整标题走 tooltip） */
export const shortTitle = t => {
  const s = String(t || '')
  return s.length > 6 ? `${s.slice(0, 6)}…` : s
}
