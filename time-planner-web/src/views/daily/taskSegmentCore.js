/**
 * 任务分段（已拆分任务）展示与交互的纯逻辑内核。
 * 不依赖 Vue / DOM，可被 node --test 直接单测。
 *
 * 主任务 estMinutes 恒等于各分段之和；主任务状态由分段推导（后端 I4），
 * 前端只负责「怎么显示、能不能操作」，不重复推导状态。
 */

export const SEGMENT_STATUS_TODO = 'TODO'
export const SEGMENT_STATUS_DONE = 'DONE'

/** 是否已拆分：有至少一个分段 */
export function hasSegments(task) {
  return Array.isArray(task?.segments) && task.segments.length > 0
}

/** 分段总数；未拆分为 0 */
export function totalSegments(task) {
  return hasSegments(task) ? task.segments.length : 0
}

/** 已完成分段数 */
export function segmentDoneCount(task) {
  if (!hasSegments(task)) return 0
  return task.segments.filter(s => s.status === SEGMENT_STATUS_DONE).length
}

/** 分段完成百分比（0–100 整数） */
export function segmentProgressPercent(task) {
  const total = totalSegments(task)
  if (!total) return 0
  return Math.round((segmentDoneCount(task) / total) * 100)
}

/** 各分段分钟之和 */
export function segmentMinutesSum(task) {
  if (!hasSegments(task)) return 0
  return task.segments.reduce((sum, s) => sum + (Number(s.estMinutes) || 0), 0)
}

/**
 * 卡片右侧的分钟文案：
 * 已拆分 → 「已做 1/2 段 · 40 分钟」；未拆分 → 「目标 30 分钟」。
 */
export function formatSegmentMinutes(task) {
  if (hasSegments(task)) {
    const done = segmentDoneCount(task)
    const total = totalSegments(task)
    return `已做 ${done}/${total} 段 · ${segmentMinutesSum(task)} 分钟`
  }
  return `目标 ${Number(task?.estMinutes) || 0} 分钟`
}

/** 任务计划总分钟（进度卡分母） */
export function plannedMinutes(task) {
  return Number(task?.estMinutes) || 0
}

/**
 * 任务已完成分钟（进度卡分子）：
 * 未拆分 → 主任务 DONE 才算整段；已拆分 → 按已完成分段累加。
 */
export function completedMinutes(task) {
  if (hasSegments(task)) {
    return task.segments
      .filter(s => s.status === SEGMENT_STATUS_DONE)
      .reduce((sum, s) => sum + (Number(s.estMinutes) || 0), 0)
  }
  return task?.status === 'DONE' ? plannedMinutes(task) : 0
}

/**
 * 是否允许在编辑弹窗里修改预估分钟。
 * 已拆分任务改总时长会与分段合计冲突，必须先取消拆分。
 */
export function canEditEstMinutes(task) {
  return !hasSegments(task)
}

/** 是否允许「缩短时长」：已拆分任务后端直接拒绝（1013），菜单不展示 */
export function canShorten(task) {
  return !hasSegments(task)
}

/** 已跳过任务的分段勾选框需禁用 */
export function segmentLocked(task) {
  return task?.status === 'SKIPPED'
}

/** 点击分段的下一状态：DONE ⇄ TODO */
export function nextSegmentStatus(segment) {
  return segment?.status === SEGMENT_STATUS_DONE ? SEGMENT_STATUS_TODO : SEGMENT_STATUS_DONE
}

/** 分段打卡请求体 */
export function buildSegmentCheckPayload(task, segment) {
  return {
    taskId: task?.id,
    segmentId: segment?.id,
    status: nextSegmentStatus(segment)
  }
}

/**
 * 主任务三点菜单的状态分支：
 * RESTORE（已跳过）→ RECORD（已完成）→ SEGMENTED（待办且已拆分）→ PLAIN（待办未拆分）。
 */
export function menuState(task) {
  if (task?.status === 'SKIPPED') return 'RESTORE'
  if (task?.status === 'DONE') return 'RECORD'
  return hasSegments(task) ? 'SEGMENTED' : 'PLAIN'
}
