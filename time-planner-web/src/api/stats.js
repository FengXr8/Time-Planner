import request from '../utils/request'

// 兼容 Date 对象与 yyyy-MM-dd 字符串（el-date-picker 配 value-format 时为字符串）
const fmt = d => {
  if (!d) return ''
  if (typeof d === 'string') return d
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

const rangeParams = (start, end) => {
  const params = {}
  if (start) params.start = fmt(start)
  if (end) params.end = fmt(end)
  return params
}

/** 总览卡片：总投入分钟、记录天数、日均、最长连续 */
export const getStatsOverview = (start, end) =>
  request.get('/stats/overview', { params: rangeParams(start, end) })

/** 按分类聚合投入（饼图） */
export const getStatsCategory = (start, end) =>
  request.get('/stats/category', { params: rangeParams(start, end) })

/** 按日投入趋势（折线图） */
export const getStatsDaily = (start, end) =>
  request.get('/stats/daily', { params: rangeParams(start, end) })

/** 打卡完成率快照（柱状图；config 可透传 silentError 等可选项） */
export const getStatsCompletion = (start, end, config = {}) =>
  request.get('/stats/completion', { params: rangeParams(start, end), ...config })

/** 计划 vs 实际投入（表格） */
export const getStatsPlanActual = () => request.get('/stats/plan-actual')

/** CSV 导出明细（返回 Blob，调用方自行保存） */
export const exportStatsCsv = (start, end) =>
  request.get('/stats/export.csv', {
    params: rangeParams(start, end),
    responseType: 'blob'
  })
