/**
 * 任务拆分弹窗的纯逻辑内核：不依赖 Vue / DOM / 接口，可被 node --test 直接单测。
 *
 * 校验顺序与后端 DailyTaskService.validateSplitMinutes 同口径：
 *   段数下限 → 段数上限 → 每段 ≥10 → 总时长 ≥20 → 合计 == 原时长
 * 前端多一层「合计不一致即禁用确认按钮」，保证不会把必然被后端拒绝的请求发出去。
 */

/** 最少段数 */
export const MIN_SEGMENTS = 2
/** 最多段数 */
export const MAX_SEGMENTS = 10
/** 每段最少分钟 */
export const MIN_SEGMENT_MINUTES = 10
/** 可拆分的最小任务时长（2 段 × 10 分钟） */
export const MIN_SPLITTABLE_MINUTES = 20
/** estMinutes 缺失时的兜底时长 */
export const FALLBACK_TOTAL_MINUTES = 60

/**
 * 把任务总时长规整为正整数；非法值回退到兜底时长。
 * @param {number|string} total
 * @returns {number}
 */
export function normalizeTotal(total) {
  const n = Number(total)
  if (!Number.isFinite(n) || n <= 0) return FALLBACK_TOTAL_MINUTES
  return Math.floor(n)
}

/**
 * 分段分钟数求和；空值 / 非法值按 0 计。
 * @param {Array<number|string>} segments
 * @returns {number}
 */
export function sumMinutes(segments) {
  if (!Array.isArray(segments)) return 0
  return segments.reduce((sum, m) => sum + (Number(m) || 0), 0)
}

/**
 * 单段输入收敛：不低于 10、向下取整。
 * @param {number|string} value
 * @returns {number}
 */
export function clampSegmentMinutes(value) {
  const n = Number(value)
  if (!Number.isFinite(n) || n < MIN_SEGMENT_MINUTES) return MIN_SEGMENT_MINUTES
  return Math.floor(n)
}

/**
 * 打开弹窗时的默认分段：两段均分，合计恒等于总时长。
 * 注意：这只是初始值，用户之后可任意改写每一段，不存在锁定。
 * @param {number} total 任务总时长
 * @returns {number[]}
 */
export function buildDefaultSegments(total) {
  const expected = normalizeTotal(total)
  const half = Math.max(MIN_SEGMENT_MINUTES, Math.round(expected / 2))
  return [half, expected - half]
}

/**
 * 快捷均分：按段数把总时长尽量平均，余数补给第一段。
 * 返回普通数组（不是受控/锁定结构），点击后每段仍可手动修改。
 * 无法满足「每段 ≥10」时返回 null，由调用方提示。
 * @param {number} total 任务总时长
 * @param {number} count 目标段数
 * @returns {number[]|null}
 */
export function evenSplitMinutes(total, count) {
  const expected = normalizeTotal(total)
  if (!Number.isInteger(count) || count < MIN_SEGMENTS || count > MAX_SEGMENTS) return null
  const base = Math.floor(expected / count)
  if (base < MIN_SEGMENT_MINUTES) return null
  const remainder = expected - base * count
  return Array.from({ length: count }, (_, i) => base + (i === 0 ? remainder : 0))
}

/**
 * 合计与总时长的差额（正数表示还差，负数表示超出）。
 * @param {Array<number|string>} segments
 * @param {number} total
 * @returns {number}
 */
export function splitDiff(segments, total) {
  return normalizeTotal(total) - sumMinutes(segments)
}

/**
 * 拆分合法性校验，返回 null 表示通过。
 * @param {Array<number|string>} segments
 * @param {number} total 任务总时长
 * @returns {{code: string, message: string}|null}
 */
export function validateSegments(segments, total) {
  const list = Array.isArray(segments) ? segments : []
  const expected = normalizeTotal(total)

  if (list.length < MIN_SEGMENTS) {
    return { code: 'SEGMENT_COUNT_LOW', message: `拆分至少需要 ${MIN_SEGMENTS} 段` }
  }
  if (list.length > MAX_SEGMENTS) {
    return { code: 'SEGMENT_COUNT_HIGH', message: `最多拆成 ${MAX_SEGMENTS} 段` }
  }
  const illegal = list.some(m => !Number.isFinite(Number(m)) || Number(m) < MIN_SEGMENT_MINUTES)
  if (illegal) {
    return { code: 'SEGMENT_MIN', message: `每段时长至少 ${MIN_SEGMENT_MINUTES} 分钟` }
  }
  if (expected < MIN_SPLITTABLE_MINUTES) {
    return { code: 'TOTAL_MIN', message: `任务时长不足 ${MIN_SPLITTABLE_MINUTES} 分钟，不可拆分` }
  }
  const sum = sumMinutes(list)
  if (sum !== expected) {
    return { code: 'SUM_MISMATCH', message: `分段合计 ${sum} 分钟与原时长 ${expected} 分钟不一致` }
  }
  return null
}

/**
 * 确认按钮是否可用。
 * @param {Array<number|string>} segments
 * @param {number} total
 * @returns {boolean}
 */
export function canSubmitSplit(segments, total) {
  return validateSegments(segments, total) === null
}

/**
 * 打开弹窗时构建初始表单状态。
 * initialSegments 有值时进入「调整拆分」，否则是「新建拆分」。
 * @param {{estMinutes?: number}} task
 * @param {Array<number>|null} initialSegments
 * @returns {{segments: number[], adjusting: boolean}}
 */
export function createSplitDraft(task, initialSegments) {
  if (Array.isArray(initialSegments) && initialSegments.length > 0) {
    return {
      adjusting: true,
      segments: initialSegments.map(m => Number(m) || MIN_SEGMENT_MINUTES)
    }
  }
  return {
    adjusting: false,
    segments: buildDefaultSegments(task?.estMinutes)
  }
}
