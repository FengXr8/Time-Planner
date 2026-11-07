import request from '../utils/request'
import * as mock from './planChat.mock'

/**
 * 模块 D 对话层 · 6 个端点封装（《B1 实现方案》§5）
 *
 * MOCK 开关：后端对话壳（plan/chat/*）尚未落地时默认走本地模拟，
 * 保证页面现在就能跑通 10 阶段收集流；后端就绪后 `VITE_PLAN_CHAT_MOCK=false` 即切真实接口，
 * 组件与 composable 零改动（模拟层返回的快照结构与真实响应完全一致）。
 */
const MOCK = String(import.meta.env.VITE_PLAN_CHAT_MOCK ?? 'true') !== 'false'

/** 供页面/调试判断当前是否走本地模拟（角标已移除，仅保留判断入口） */
export const isMockChat = MOCK

/** 创建会话：返回 sessionId + 第一问 + view；OPEN 会话达 3 个时 409（data 为未结束会话列表） */
export const createChatSession = () =>
  MOCK ? mock.createSession() : request.post('/plan-chat/sessions', null, { silentError: true })

/** 恢复会话：消息全量 + stage/slots/planId/planStatus/degraded（planStatus 为联查实时值） */
export const getChatSession = id =>
  MOCK ? mock.getSession(id) : request.get(`/plan-chat/sessions/${id}`, { silentError: true })

/** 发一轮文本：clientMsgId 幂等，409 带快照；LLM 参与点最坏 ~17s，超时给到 30s */
export const sendChatMessage = (id, payload = {}) =>
  MOCK
    ? mock.sendMessage(id, payload)
    : request.post(`/plan-chat/sessions/${id}/messages`, payload, { timeout: 30000, silentError: true })

/** 确定性控件提交：携带 expectVersion 做 CAS，409 带快照 */
export const confirmChatSlot = (id, payload = {}) =>
  MOCK
    ? mock.confirmSlot(id, payload)
    : request.post(`/plan-chat/sessions/${id}/confirm`, payload, { silentError: true })

/** 提交生成：返回 planId + planStatus（FAILED 重试复用同一 planId） */
export const generateChatPlan = id =>
  MOCK ? mock.generate(id) : request.post(`/plan-chat/sessions/${id}/generate`, null, { silentError: true })

/** 关闭会话：数据不删（生成中允许，异步照常完成） */
export const closeChatSession = id =>
  MOCK ? mock.closeSession(id) : request.delete(`/plan-chat/sessions/${id}`, { silentError: true })
