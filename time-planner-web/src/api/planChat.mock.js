/**
 * 模块 D 对话层 · 本地模拟适配器（后端对话壳未上线时使用）
 *
 * 作用：让前端在没有任何后端接口的情况下，也能把《B1》的 10 阶段收集流完整点一遍，
 *      用来做视觉验收与交互回归；也用于答辩前的离线演示兜底。
 * 边界：只模拟“快照语义”（stage / slots / status / version / messages），
 *      不调用 LLM、不落库、不生成真实计划——GENERATING 结束后 planStatus=DRAFT 但 planId=null，
 *      页面据此显示「演示完成」卡，绝不伪造计划树去骗预览页。
 * 切换：api/planChat.js 顶部 VITE_PLAN_CHAT_MOCK，默认 true；后端就绪后置 false 即走真实接口。
 *
 * 约定：本适配器不主动下发 view（只给 stage），由前端按 chatText.js 的 FALLBACK_VIEW 兜底渲染，
 * 这样模拟层与视图层零耦合，也顺便验证了"后端未下发 view 时前端仍可跑通"的降级路径。
 */
const CREATE_LATENCY = 260 // ms，模拟网络往返
const SEND_LATENCY = 420
const GENERATE_DELAY = 2600 // 演示生成耗时（前端 2s 轮询一次即可看到状态变化）

const delay = ms => new Promise(resolve => setTimeout(resolve, ms))
const nowIso = () => new Date().toISOString()
const clone = value => JSON.parse(JSON.stringify(value))

let seq = 0
let session = null

const newMessage = (role, content, stage, meta) => ({
  id: ++seq,
  role,
  content,
  stage,
  meta: meta || null,
  createdAt: nowIso()
})

/** 构造与后端一致的错误体：axios 拦截器按 error.response.status 判定 */
const httpError = (status, message) => {
  const error = new Error(message)
  error.response = { status, data: { code: status, message, data: snapshot() } }
  return error
}

const snapshot = () => (session ? clone(session) : null)

const setStage = stage => {
  session.stage = stage
  session.view = null // 交给前端 FALLBACK_VIEW 兜底
}

const agentSay = (content, extra = {}) => {
  const message = newMessage('AGENT', content, session.stage, extra.meta)
  session.messages.push(message)
  if (extra.pendingConfirm !== undefined) session.pendingConfirm = extra.pendingConfirm
  return message
}

/* ------------------------------ 解析工具（模拟后端确定性解析器） ------------------------------ */

const GOAL_TYPE_RULES = [
  { re: /考研|考公|升学|专升本|保研|高考|读研/, label: '升学考试', goalType: 'EXAM' },
  { re: /资格|证|四六级|教资|CPA|执医|法考|雅思|托福/, label: '资格证书', goalType: 'SKILL' },
  { re: /技能|吉他|编程|健身|写作|口语/, label: '其他学习目标', goalType: 'SKILL' }
]

const matchGoalType = text => {
  const hit = GOAL_TYPE_RULES.find(rule => rule.re.test(text))
  return hit || { label: '其他学习目标', goalType: 'SKILL' }
}

const inferSubjects = (goalType, text) => {
  if (/数学|学科教学|教育/.test(text)) return ['思想政治理论', '英语（二）', '教育综合（333）', '数学专业课']
  if (/计算机|408|软件/.test(text)) return ['思想政治理论', '英语（一）', '数学（一）', '408 计算机学科专业基础']
  if (/英语|翻译|雅思|托福/.test(text)) return ['英语基础', '阅读专项', '写作专项']
  if (goalType === 'EXAM') return ['公共课', '专业课一', '专业课二']
  return ['基础入门', '专项练习', '综合应用']
}

const lastDayOfMonth = (year, month) => new Date(year, month, 0).getDate()

/** 日期确定性解析：只覆盖 §2.2 的常见格式，其余交给“模板重问” */
export function parseDeadline(text, today = new Date()) {
  const year = today.getFullYear()
  const raw = String(text || '')

  let m = raw.match(/(\d{4})\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})\s*日?/)
  if (m) return toIso(Number(m[1]), Number(m[2]), Number(m[3]))

  m = raw.match(/明年\s*(\d{1,2})\s*月/)
  if (m) return toIso(year + 1, Number(m[1]), lastDayOfMonth(year + 1, Number(m[1])))

  m = raw.match(/(\d{4})\s*年\s*(\d{1,2})\s*月/)
  if (m) return toIso(Number(m[1]), Number(m[2]), lastDayOfMonth(Number(m[1]), Number(m[2])))

  if (/明年年底|明年年末/.test(raw)) return `${year + 1}-12-31`
  if (/年底|年末/.test(raw)) return `${year}-12-31`

  m = raw.match(/(\d{1,2})\s*月/)
  if (m) {
    const month = Number(m[1])
    const candidate = toIso(year, month, lastDayOfMonth(year, month))
    // 本月已过则顺延到明年，避免一开口就填到过去
    const isPast = new Date(candidate) < new Date(today.toDateString())
    return isPast ? toIso(year + 1, month, lastDayOfMonth(year + 1, month)) : candidate
  }
  return null
}

const toIso = (y, m, d) => {
  const date = new Date(y, m - 1, d)
  if (Number.isNaN(date.getTime())) return null
  const pad = n => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

export const formatCn = iso => {
  const m = String(iso || '').match(/^(\d{4})-(\d{2})-(\d{2})/)
  return m ? `${Number(m[1])}年${Number(m[2])}月${Number(m[3])}日` : iso
}

const parseHours = text => {
  const raw = String(text || '')
  const m = raw.match(/(\d+(?:\.\d+)?)\s*(?:个)?\s*(小时|h|H)/)
  if (!m) return null
  const amount = Number(m[1])
  const perDay = /每天|每日|一天/.test(raw)
  const weekly = perDay ? amount * 7 : amount
  return Math.min(70, Math.max(0.5, Math.round(weekly * 2) / 2))
}

/* ------------------------------ 阶段推进 ------------------------------ */

const askGoalType = () => {
  setStage('GOAL_TYPE')
  agentSay('你好，我来帮你把学习目标拆成一份可执行的计划。\n你这次主要想准备什么？')
}

const askGoalDetail = () => {
  setStage('GOAL_DETAIL')
  agentSay('收到。想考哪所学校、哪个专业（或想练到什么程度）？说得越具体，后面的科目建议越准。')
}

const askSubjects = () => {
  setStage('SUBJECT_CONFIRM')
  const list = (session.slots.subjects || []).join(' / ')
  agentSay(`我按常见情况整理了一份科目初稿：\n${list}\n请核对招生目录后，在下方增删改并确认。`, {
    meta: { control: 'SUBJECT_EDITOR', display: list }
  })
}

const askDeadline = () => {
  setStage('DEADLINE')
  agentSay('你计划在什么时候参加考试？可以说“明年12月”，也可以直接选具体日期。')
}

const askHabit = () => {
  setStage('HABIT')
  agentSay('日期收到。接下来是学习习惯：每周大概能稳定投入多少小时？')
}

const askAssess = () => {
  setStage('ASSESS')
  agentSay('了解。你目前的基础更接近下面哪一档？')
}

const askMaterial = () => {
  setStage('MATERIAL')
  agentSay('有计划用的教材目录或考纲要点吗？粘贴进来可以拆得更细；没有也可以跳过。')
}

const askSummary = () => {
  setStage('SUMMARY_CONFIRM')
  agentSay('信息齐了，请核对下面的摘要。确认无误就生成计划；哪一项要改，点它右侧的“修改”。')
}

/** 阶段跳转（SUMMARY 的逐项“修改”复用） */
const gotoSlot = field => {
  const map = {
    goalType: askGoalType,
    title: askGoalDetail,
    subjects: askSubjects,
    deadline: askDeadline,
    weeklyHours: askHabit,
    baseLevel: askAssess,
    referenceMaterial: askMaterial
  }
  const fn = map[field] || askSummary
  agentSay(`好，我们回到「${map[field] ? fieldName(field) : '摘要'}」这一步重新确认。`)
  fn()
}

const fieldName = field => ({
  goalType: '目标类型',
  title: '目标详情',
  subjects: '备考科目',
  deadline: '考试日期',
  weeklyHours: '每周投入',
  baseLevel: '基础水平',
  referenceMaterial: '教材目录'
}[field] || '摘要')

/* ------------------------------ 对外接口（签名与真实 API 一致） ------------------------------ */

export async function createSession() {
  await delay(CREATE_LATENCY)
  seq = 0
  session = {
    sessionId: 1,
    stage: 'IDLE',
    status: 'OPEN',
    slots: { _v: 1 },
    msgCount: 0,
    version: 0,
    degraded: 0,
    planId: null,
    planStatus: null,
    view: null,
    pendingConfirm: null,
    messages: [],
    generatedAt: null
  }
  askGoalType()
  session.version = 1
  return snapshot()
}

export async function getSession(id) {
  await delay(120)
  if (!session || Number(id) !== session.sessionId) throw httpError(404, '会话不存在或已删除')
  // 演示用的“异步生成”：过了 GENERATE_DELAY 就让计划状态翻到 DRAFT
  if (session.status === 'GENERATING' && session.generatedAt && Date.now() - session.generatedAt > GENERATE_DELAY) {
    session.planStatus = 'DRAFT'
  }
  return snapshot()
}

export async function sendMessage(id, payload = {}) {
  await delay(SEND_LATENCY)
  if (!session || Number(id) !== session.sessionId) throw httpError(404, '会话不存在或已删除')
  if (session.status !== 'OPEN') throw httpError(409, '会话已不在收集状态')

  const text = String(payload.content || '').trim()
  if (!text) throw httpError(400, '内容不能为空')
  if (text.length > 5000) throw httpError(400, '内容过长（最多 5000 字）')

  // clientMsgId 幂等：命中则原样返回，不重复插入
  if (payload.clientMsgId && session.messages.some(m => m.clientMsgId === payload.clientMsgId)) {
    return snapshot()
  }

  session.msgCount += 1
  const userMessage = newMessage('USER', text, session.stage)
  userMessage.clientMsgId = payload.clientMsgId || null
  session.messages.push(userMessage)

  const stageBefore = session.stage
  switch (stageBefore) {
    case 'IDLE':
    case 'GOAL_TYPE': {
      const hit = matchGoalType(text)
      Object.assign(session.slots, { goalType: hit.goalType, goalTypeLabel: hit.label })
      session.slots.goalDetail = text.slice(0, 200)
      session.slots.title = `${hit.label} · ${text}`.slice(0, 100)
      session.messages.push(newMessage('AGENT', `好的，目标类型记为「${hit.label}」。`, session.stage, {
        control: 'CHIPS',
        display: hit.label
      }))
      askGoalDetail()
      break
    }
    case 'GOAL_DETAIL': {
      session.slots.goalDetail = text.slice(0, 200)
      session.slots.title = `${session.slots.goalTypeLabel || '学习'} · ${text}`.slice(0, 100)
      session.slots.subjects = inferSubjects(session.slots.goalType, text)
      askSubjects()
      break
    }
    case 'DEADLINE': {
      const iso = parseDeadline(text)
      if (!iso) {
        session.messages.push(newMessage('AGENT', '这个日期我还不能确定。可以说“2027-12-20”“2027年12月”或“明年12月”。', session.stage))
        break
      }
      agentSay(`我理解为 ${formatCn(iso)}，请确认是否是准确的考试日期。`, {
        pendingConfirm: { kind: 'DEADLINE', value: iso, display: formatCn(iso) }
      })
      break
    }
    case 'HABIT': {
      const hours = parseHours(text)
      if (hours === null) {
        session.messages.push(newMessage('AGENT', '请给一个具体的小时数，例如“每周 14 小时”或“每天 2 小时”。', session.stage))
        break
      }
      session.slots.weeklyHours = hours
      session.messages.push(newMessage('AGENT', `按每周 ${hours} 小时来安排。`, session.stage, {
        control: 'NUMBER',
        display: `${hours} 小时/周`
      }))
      askAssess()
      break
    }
    case 'MATERIAL': {
      session.slots.referenceMaterial = text.slice(0, 5000)
      session.messages.push(newMessage('AGENT', '目录收到，会用它来细化任务顺序。', session.stage))
      askSummary()
      break
    }
    default:
      session.messages.push(newMessage('AGENT', '这一步请用上方的选项继续；需要修改摘要项就点“修改”。', session.stage))
  }

  session.version += 1
  return snapshot()
}

export async function confirmSlot(id, payload = {}) {
  await delay(200)
  if (!session || Number(id) !== session.sessionId) throw httpError(404, '会话不存在或已删除')
  if (session.status !== 'OPEN') throw httpError(409, '会话已不在收集状态')
  if (payload.expectVersion !== undefined && Number(payload.expectVersion) !== session.version) {
    // 与后端一致：CAS 失败返回 409 + 完整快照，前端先重绘再判断
    throw httpError(409, '会话已更新，请以最新状态为准')
  }

  const { opKind, payload: data = {} } = payload
  switch (opKind) {
    case 'SET_GOAL_TYPE': {
      const goalType = data.goalType === 'SKILL' ? 'SKILL' : 'EXAM'
      const label = data.goalTypeLabel || (goalType === 'EXAM' ? '升学考试' : '资格证书')
      Object.assign(session.slots, { goalType, goalTypeLabel: label })
      agentEcho('目标类型', label)
      askGoalDetail()
      break
    }
    case 'SET_SUBJECTS': {
      const subjects = (data.subjects || []).map(s => String(s).trim()).filter(Boolean).slice(0, 12)
      if (!subjects.length) throw httpError(400, '至少保留 1 个科目')
      session.slots.subjects = subjects
      agentEcho('备考科目', subjects.join(' / '))
      askDeadline()
      break
    }
    case 'ACCEPT_DEADLINE': {
      if (!session.pendingConfirm) throw httpError(400, '没有待确认的日期')
      session.slots.deadline = session.pendingConfirm.value
      const display = session.pendingConfirm.display
      session.pendingConfirm = null
      agentEcho('考试日期', display)
      askHabit()
      break
    }
    case 'SET_DEADLINE': {
      const iso = toIsoOnly(data.deadline)
      if (!iso) throw httpError(400, '日期格式不正确')
      session.slots.deadline = iso
      session.pendingConfirm = null
      agentEcho('考试日期', formatCn(iso))
      askHabit()
      break
    }
    case 'SET_HOURS': {
      const hours = Number(data.weeklyHours)
      if (!Number.isFinite(hours) || hours < 0.5 || hours > 70) throw httpError(400, '每周投入需在 0.5~70 小时之间')
      session.slots.weeklyHours = hours
      agentEcho('每周投入', `${hours} 小时/周`)
      askAssess()
      break
    }
    case 'SET_BASE_LEVEL': {
      const level = ['ZERO', 'BASIC', 'INTERMEDIATE', 'ADVANCED'].includes(data.baseLevel) ? data.baseLevel : null
      if (!level) throw httpError(400, '基础水平取值不正确')
      session.slots.baseLevel = level
      agentEcho('基础水平', { ZERO: '零基础', BASIC: '入门基础', INTERMEDIATE: '中等水平', ADVANCED: '扎实进阶' }[level])
      askMaterial()
      break
    }
    case 'SET_MATERIAL': {
      session.slots.referenceMaterial = String(data.referenceMaterial || '').slice(0, 5000)
      agentEcho('教材目录', `已记录 ${session.slots.referenceMaterial.length} 字`)
      askSummary()
      break
    }
    case 'SKIP_MATERIAL': {
      session.slots.referenceMaterial = ''
      agentEcho('教材目录', '已跳过')
      askSummary()
      break
    }
    case 'GOTO_SLOT': {
      session.pendingConfirm = null
      gotoSlot(data.field)
      break
    }
    default:
      throw httpError(400, `未支持的操作：${opKind}`)
  }

  session.version += 1
  return snapshot()
}

const toIsoOnly = value => {
  const m = String(value || '').match(/^(\d{4})-(\d{2})-(\d{2})/)
  return m ? `${m[1]}-${m[2]}-${m[3]}` : null
}

const agentEcho = (label, display) => {
  const message = newMessage('AGENT', `${label}已记下：${display}`, session.stage, {
    control: 'READONLY',
    display
  })
  session.messages.push(message)
}

export async function generate(id) {
  await delay(300)
  if (!session || Number(id) !== session.sessionId) throw httpError(404, '会话不存在或已删除')
  if (session.status === 'GENERATING' && session.planStatus !== 'FAILED') return snapshot()
  session.status = 'GENERATING'
  session.stage = 'GENERATING'
  session.view = null
  session.pendingConfirm = null
  session.generatedAt = Date.now()
  session.planStatus = 'GENERATING'
  session.version += 1
  agentSay('已提交生成，正在为你拆分阶段与任务…')
  return snapshot()
}

export async function closeSession(id) {
  await delay(120)
  if (!session || Number(id) !== session.sessionId) throw httpError(404, '会话不存在或已删除')
  session.status = 'CLOSED'
  session.version += 1
  return snapshot()
}

/** 供页面展示目标类型 chip 的兜底文案（真实通道由后端下发） */
export const MOCK_HINT = '本地模拟会话，不产生真实计划'
