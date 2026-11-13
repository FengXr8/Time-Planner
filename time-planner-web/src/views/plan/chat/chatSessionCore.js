/**
 * 模块 D 对话层 · 纯函数核心（无 Vue / 无 DOM / 无请求依赖）
 *
 * 抽出来的目的：applySnapshot 的“整体替换”语义、planStatus 路由分支、必填校验
 * 这三块最容易在联调时出错，做成纯函数后可用 node --test 直接覆盖（见 chatSessionCore.test.js）。
 * 约定：本文件不得 import 任何 .vue / element-plus / axios。
 */

/** 快照初始值（与《B1 实现方案》§2.3 状态组合表一致） */
export const emptySnapshot = () => ({
  sessionId: null,
  stage: 'IDLE',
  status: 'OPEN', // OPEN | GENERATING | CLOSED
  slots: { _v: 1 },
  msgCount: 0,
  version: 0,
  degraded: 0,
  planId: null,
  planStatus: null,
  view: null,
  pendingConfirm: null,
  messages: []
})

/** 生成链的权威状态都在 study_plan.status，会话只为“已提交”标记 */
export const PLAN_TERMINAL_OK = ['CONFIRMED', 'PAUSED', 'COMPLETED']

/**
 * 生成态路由（§4.5）：决定页面进对话、轮询、重试、预览还是跳列表
 * @param {{status?:string, stage?:string, planStatus?:string}} s
 * @returns {'CHAT'|'POLLING'|'PREVIEW'|'RETRY'|'TO_LIST'}
 */
export function routeByPlanStatus({ status, stage, planStatus } = {}) {
  // 用户已放弃的会话永远只读留在对话页，不能被 planStatus 带去预览/跳转
  if (status === 'CLOSED') return 'CHAT'
  const submitted = status === 'GENERATING' || stage === 'GENERATING'
  if (!submitted) return 'CHAT'
  if (planStatus === 'DRAFT') return 'PREVIEW'
  if (planStatus === 'FAILED') return 'RETRY'
  if (PLAN_TERMINAL_OK.includes(planStatus)) return 'TO_LIST'
  // 计划还没落库、或后端尚无 planStatus：继续等
  return 'POLLING'
}

/**
 * 快照整体替换（不是增量合并）。
 * 幂等命中、409 重绘、首次加载、轮询收敛全部走这条路径——只有整体替换能保证多标签页/重发不乱序。
 * undefined 视为“服务端本次未下发该字段”，保留旧值；null 视为“服务端明确置空”。
 */
export function mergeSnapshot(prev, data = {}) {
  const base = prev || emptySnapshot()
  const pick = (key) => (data[key] === undefined ? base[key] : data[key])
  return {
    ...base,
    sessionId: pick('sessionId'),
    stage: pick('stage'),
    status: pick('status'),
    slots: data.slots || base.slots,
    msgCount: pick('msgCount'),
    version: pick('version'),
    degraded: pick('degraded'),
    planId: pick('planId'),
    planStatus: pick('planStatus'),
    // 日期确认卡一旦被接受，服务端就不再下发，故缺省必须清空而不是保留；
    // messages 同理：服务端明确返回空数组时视为清空，只有字段缺省才沿用旧值
    pendingConfirm: data.pendingConfirm || null,
    messages: Array.isArray(data.messages) ? data.messages : base.messages
  }
}

/** 槽位是否已填（subjects 看数组长度，weeklyHours 看正数） */
export function hasSlot(slots, key) {
  const v = (slots || {})[key]
  if (Array.isArray(v)) return v.length > 0
  if (key === 'weeklyHours') return Number(v) > 0
  return v !== undefined && v !== null && String(v).trim() !== ''
}

/** 必填 6 项，与后端 ChatSlotCodec.validateRequiredSlots 同构；只用于前端置灰与高亮，提交以服务端为准 */
export const REQUIRED_SLOTS = ['goalType', 'title', 'subjects', 'deadline', 'weeklyHours', 'baseLevel']

/** 返回缺失字段清单（顺序与 REQUIRED_SLOTS 一致，便于直接展示） */
export function validateRequiredSlots(slots) {
  return REQUIRED_SLOTS.filter(k => !hasSlot(slots, k))
}

/** '2027-12-20' / '2027/12/20' → '2027年12月20日'；不可解析时原样返回 */
export function formatDeadline(value) {
  if (!value) return ''
  const m = String(value).match(/^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})/)
  if (!m) return String(value)
  return `${Number(m[1])}年${Number(m[2])}月${Number(m[3])}日`
}

/** 发送按钮与输入框是否可用（30 轮后锁输入，确定性控件仍可用） */
export function composerMode({ status, stage, msgCount }, maxMsgCount = 30) {
  if (status === 'CLOSED') return 'HIDDEN'
  if (status === 'GENERATING' || stage === 'GENERATING') return 'HIDDEN'
  if (msgCount >= maxMsgCount) return 'LOCKED'
  return 'TEXT'
}

/** 生成结果是否可进入预览编辑（mock 通道没有真实 planId，需要单独收口） */
export function canPreview(planId) {
  return Number(planId) > 0
}
