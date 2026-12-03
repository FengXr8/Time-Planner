/**
 * 打卡日历共用日期工具（热力月历 / 迷你周历共用一套日期口径）
 */

export const pad = n => String(n).padStart(2, '0')

export const fmtDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`

export const todayStr = () => fmtDate(new Date())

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
