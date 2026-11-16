/**
 * 模块 D 对话层 · 会话编排（唯一数据源）
 *
 * 对应《模块D-对话层前端设计方案》§4：
 *  - 快照整体替换（不是增量合并）——幂等命中 / 409 重绘 / 首次加载 / 轮询收敛共用一条路径
 *  - 发送走 clientMsgId 幂等 + 乐观插入；超时保留气泡可重发
 *  - confirm 走 expectVersion CAS；409 先重绘再判断，避免"其实已生效"却提示失败
 *  - 生成态按 planStatus 路由（§4.5），轮询超 120s 只降级不判失败（§4.6）
 *
 * 本文件不碰 DOM，所有交互状态由组件 props/emits 承接，便于单测与复用。
 */
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  closeChatSession,
  confirmChatSlot,
  createChatSession,
  generateChatPlan,
  getChatSession,
  isMockChat,
  sendChatMessage
} from '../../../api/planChat'
import { getPlan } from '../../../api/plan'
import {
  canPreview,
  composerMode,
  emptySnapshot,
  mergeSnapshot,
  routeByPlanStatus,
  validateRequiredSlots
} from './chatSessionCore.js'
import { normalizeView } from './chatText'

const KEY_SID = 'tp_chat_sid'

/** 轮询节奏：60 次 × 2s 后转 5s，硬上限 20 分钟（对齐后端生成租约） */
const POLL_FAST = 2000
const POLL_SLOW = 5000
const POLL_FAST_TIMES = 60
const POLL_DEADLINE = 20 * 60 * 1000

const uuid = () => {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  return `m-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

export function useChatSession() {
  const snap = reactive(emptySnapshot())
  const loading = ref(false)
  const busy = ref(false) // confirm / generate 在途
  const sending = ref(false) // messages 在途
  const mode = ref('CHAT') // CHAT | POLLING | RETRY | PREVIEW | DISPATCH | TO_LIST
  const plan = ref(null) // DRAFT 后交给 PlanPreviewStep
  const dispatchResult = ref(null)
  const slowPoll = ref(false)
  const elapsed = ref(0)
  const conflictSessions = ref(null) // 创建会话 409：未结束会话列表
  const failedText = ref('') // 发送超时待重发的原文
  let failedClientId = ''

  let pollTimer = null
  let pollStarted = 0
  let pollCount = 0

  const missing = computed(() => validateRequiredSlots(snap.slots))
  const composer = computed(() => composerMode(snap))
  const readonly = computed(() => snap.status === 'CLOSED')

  /* ------------------------------ 快照应用 ------------------------------ */

  const remember = id => {
    if (id) localStorage.setItem(KEY_SID, String(id))
  }

  const stopPolling = () => {
    if (pollTimer) {
      clearTimeout(pollTimer)
      pollTimer = null
    }
  }

  const loadPlan = async () => {
    if (!canPreview(snap.planId)) return null
    try {
      plan.value = await getPlan(snap.planId)
      return plan.value
    } catch {
      return null
    }
  }

  /** 生成态轮询：先轮计划详情（一次拿到整棵树），mock 无 planId 时退回轮会话 */
  const pollOnce = async () => {
    pollCount += 1
    elapsed.value = Math.round((Date.now() - pollStarted) / 1000)
    if (Date.now() - pollStarted > POLL_DEADLINE) {
      stopPolling()
      slowPoll.value = false
      ElMessage.warning('生成等待超时，请到计划列表查看结果')
      return
    }
    try {
      if (canPreview(snap.planId)) {
        const detail = await getPlan(snap.planId)
        if (detail.status === 'DRAFT') {
          plan.value = detail
          stopPolling()
          slowPoll.value = false
          mode.value = 'PREVIEW'
          return
        }
        if (detail.status === 'FAILED') {
          stopPolling()
          slowPoll.value = false
          snap.planStatus = 'FAILED'
          mode.value = 'RETRY'
          return
        }
        if (['CONFIRMED', 'PAUSED', 'COMPLETED'].includes(detail.status)) {
          stopPolling()
          slowPoll.value = false
          mode.value = 'TO_LIST'
          return
        }
      } else {
        const data = await getChatSession(snap.sessionId)
        applySnapshot(data)
        if (mode.value !== 'POLLING') return
      }
    } catch {
      // 单次轮询失败不算失败，继续等（网络抖动 / 后端重启）
    }
    if (pollCount === POLL_FAST_TIMES) slowPoll.value = true
    if (pollTimer) pollTimer = setTimeout(pollOnce, slowPoll.value ? POLL_SLOW : POLL_FAST)
  }

  const startPolling = () => {
    if (pollTimer) return
    pollStarted = Date.now()
    pollCount = 0
    elapsed.value = 0
    pollTimer = setTimeout(pollOnce, POLL_FAST)
  }

  /**
   * 快照整体替换：所有成功响应、409 重绘、恢复会话都走这里。
   * 顺带完成三件事：视图兜底、生成态路由、轮询启停。
   */
  const applySnapshot = data => {
    if (!data) return
    Object.assign(snap, mergeSnapshot(snap, data))
    snap.view = normalizeView(data.view, snap.stage)
    remember(snap.sessionId)
    mode.value = routeByPlanStatus(snap)
    if (mode.value === 'POLLING') {
      startPolling()
    } else {
      stopPolling()
    }
    if (mode.value === 'PREVIEW') loadPlan()
  }

  /** 409 / 断线后重新拉一次会话（不吞异常，调用方决定提示） */
  const refresh = async () => {
    const data = await getChatSession(snap.sessionId)
    applySnapshot(data)
    return data
  }

  /* ------------------------------ 初始化 / 新建 / 结束 ------------------------------ */

  const create = async () => {
    try {
      const data = await createChatSession()
      applySnapshot(data)
      return true
    } catch (error) {
      if (error.response?.status === 409) {
        // 未结束会话已达上限：把列表交给页面弹层，让用户恢复或结束旧会话
        conflictSessions.value = error.response.data?.data || []
        return false
      }
      throw error
    }
  }

  /** 进入页面：?sid → localStorage → 新建；404 视为已删/跨用户，清缓存后新建 */
  const bootstrap = async sidFromRoute => {
    loading.value = true
    stopPolling()
    try {
      const sid = sidFromRoute || localStorage.getItem(KEY_SID)
      if (sid) {
        try {
          const data = await getChatSession(sid)
          // 已生成过计划且会话已 CLOSED → 自动清缓存，每次进来都是全新对话
          if (data.status === 'CLOSED' && data.planId) {
            localStorage.removeItem(KEY_SID)
            return await create()
          }
          applySnapshot(data)
          return true
        } catch (error) {
          if (error.response?.status !== 404) throw error
          localStorage.removeItem(KEY_SID)
        }
      }
      return await create()
    } catch (error) {
      ElMessage.error(error.response?.data?.message || '会话初始化失败，请稍后重试')
      return false
    } finally {
      loading.value = false
    }
  }

  /** 新建对话：先结束当前会话再建（OPEN ≤ 3，数据不删） */
  const newSession = async () => {
    if (snap.sessionId) {
      try {
        await closeChatSession(snap.sessionId)
      } catch {
        // 结束失败不阻塞新建：后端会把超额会话挡住并返回 409
      }
    }
    localStorage.removeItem(KEY_SID)
    Object.assign(snap, emptySnapshot())
    plan.value = null
    dispatchResult.value = null
    return create()
  }

  /** 结束本次对话：返回 true 表示已关闭，页面据此跳列表 */
  const close = async () => {
    if (!snap.sessionId) return true
    try {
      await closeChatSession(snap.sessionId)
      Object.assign(snap, mergeSnapshot(snap, { status: 'CLOSED' }))
      localStorage.removeItem(KEY_SID)
      return true
    } catch (error) {
      ElMessage.error(error.response?.data?.message || '结束对话失败')
      return false
    }
  }

  /* ------------------------------ 发送 / 确认 / 生成 ------------------------------ */

  const send = async text => {
    const value = String(text || '').trim()
    if (!value || busy.value || sending.value) return
    if (composer.value !== 'TEXT') return

    // 同一个 clientMsgId 在 pending / 重发期间保持不变，命中服务端幂等键不会产生第二条消息
    const clientMsgId = failedClientId || uuid()
    failedClientId = clientMsgId
    const tmpId = `tmp-${clientMsgId}`
    const before = { stage: snap.stage, msgCount: snap.msgCount }
    sending.value = true
    snap.messages = [
      ...snap.messages,
      { id: tmpId, role: 'USER', content: value, stage: snap.stage, createdAt: new Date().toISOString(), _pending: true }
    ]

    try {
      applySnapshot(await sendChatMessage(snap.sessionId, { content: value, clientMsgId }))
      failedClientId = ''
      failedText.value = ''
    } catch (error) {
      const status = error.response?.status
      if (status === 409) {
        snap.messages = snap.messages.filter(m => m.id !== tmpId)
        try {
          await refresh()
        } catch {
          /* 重绘失败就保持原样，用户可手动再发 */
        }
        const advanced = snap.stage !== before.stage || snap.msgCount > before.msgCount
        if (!advanced) ElMessage.warning('上一轮还在处理，已为你刷新到最新状态')
        failedClientId = ''
        failedText.value = ''
      } else if (error.code === 'ECONNABORTED' || !error.response) {
        // 超时/断网：气泡留着并标红，可用同一 clientMsgId 重发
        snap.messages = snap.messages.map(m =>
          m.id === tmpId ? { ...m, _pending: false, _failed: true } : m
        )
        failedText.value = value
        ElMessage.warning('发送超时，可点消息旁的「重发」再试一次')
      } else {
        snap.messages = snap.messages.filter(m => m.id !== tmpId)
        failedClientId = ''
        ElMessage.error(error.response?.data?.message || '发送失败，请稍后重试')
      }
    } finally {
      sending.value = false
    }
  }

  const retrySend = () => {
    if (failedText.value) send(failedText.value)
  }

  /**
   * 确定性控件提交（CAS）：
   * 409 时先重绘，只要槽位/阶段已经变成目标值或阶段已前进，就静默——用户看到的就是结果。
   */
  const confirm = async ({ opKind, payload = {} }) => {
    if (busy.value || sending.value) return
    busy.value = true
    const before = { stage: snap.stage, slots: JSON.stringify(snap.slots) }
    try {
      applySnapshot(await confirmChatSlot(snap.sessionId, { opKind, payload, expectVersion: snap.version }))
    } catch (error) {
      const status = error.response?.status
      if (status === 409) {
        try {
          await refresh()
        } catch {
          /* 重绘失败时下面的判定会用旧值，提示用户重试即可 */
        }
        const applied = snap.stage !== before.stage || JSON.stringify(snap.slots) !== before.slots
        if (!applied) ElMessage.warning('操作未生效，请重试')
      } else if (status === 400) {
        ElMessage.error(error.response?.data?.message || '提交失败，请检查填写内容')
      } else {
        ElMessage.error(error.response?.data?.message || '提交失败，请稍后重试')
      }
    } finally {
      busy.value = false
    }
  }

  /** 提交生成：mock 通道 planId 为空，路由由页面按 canPreview 收口 */
  const generate = async () => {
    if (busy.value) return
    if (missing.value.length) {
      ElMessage.warning('还有必填信息没补齐，请先完成标红的项目')
      return
    }
    busy.value = true
    try {
      applySnapshot(await generateChatPlan(snap.sessionId))
    } catch (error) {
      ElMessage.error(error.response?.data?.message || '提交生成失败，请稍后重试')
    } finally {
      busy.value = false
    }
  }

  /** 手动刷新生成状态（长时等待降级后给用户的自救按钮） */
  const refreshStatus = async () => {
    try {
      if (canPreview(snap.planId)) {
        await pollOnce()
      } else {
        applySnapshot(await getChatSession(snap.sessionId))
      }
    } catch {
      ElMessage.warning('刷新失败，请稍后再试')
    }
  }

  const setDispatched = (p, result) => {
    plan.value = p
    dispatchResult.value = result
    mode.value = 'DISPATCH'
  }

  return {
    // 状态
    snap,
    loading,
    busy,
    sending,
    mode,
    plan,
    dispatchResult,
    slowPoll,
    elapsed,
    conflictSessions,
    failedText,
    isMock: isMockChat,
    // 派生
    missing,
    composer,
    readonly,
    // 动作
    bootstrap,
    newSession,
    close,
    send,
    retrySend,
    confirm,
    generate,
    refresh,
    refreshStatus,
    setDispatched,
    applySnapshot
  }
}
