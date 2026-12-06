/**
 * 模块 D 对话层 · 界面固定文案 + 前端兜底契约
 *
 * 口径（严格模板）：用户能看到的“对话内容”100% 来自服务端 StageTexts；
 * 本文件只承载前端职责——界面标签、7 步进度表、控件兜底视图、示例句式。
 * 后端下发 view 时优先用后端的；未下发才落到 FALLBACK_VIEW，因此后端补齐后本文件无需改动。
 */
import { formatDeadline, hasSlot } from './chatSessionCore.js'

export const UI_TEXT = {
  pageTitle: '专属计划制定',
  pageSubtitle: '回答几个问题，系统会整理目标并生成可编辑的学习计划。',
  assistantName: '✦ 学习规划助手',
  badgeSaved: '● 对话已保存',
  badgeGenerating: '● 生成中',
  badgeClosed: '● 本次对话已结束',
  newSession: '新建对话',
  closeSession: '结束对话',
  progressTitle: '创建进度',
  slotsTitle: '已收集的信息',
  tip: '提示：科目建议由智能体整理，请以最新招生目录为准。确认后仍可在计划预览中编辑。',
  toForm: '切换到简化表单',
  resumeTitle: '继续之前的对话',
  composerHint: '回答内容仅用于完善本次计划 · 也可以随时修改已填写的信息',
  lockedHint: '本次对话的文本轮数已达上限，请继续使用上方的选项完成填写。',
  closedHint: '本次对话已结束，仅可查看历史内容。',
  pendingText: '正在整理…',
  slowPoll: '仍在生成中，可以先离开本页，稍后在列表里查看结果。',
  retryTip: '生成失败不影响已填写的内容，重新生成会复用这一次的填写结果。'
}

/** 输入区「快捷建议」：只填进输入框，不发请求（后端无此能力，纯前端便利） */
export const EXAMPLES = {
  GOAL_TYPE: '考研，想考华南师范大学的学科教学（数学）',
  GOAL_DETAIL: '华南师范大学 学科教学（数学），希望一次上岸',
  DEADLINE: '明年12月',
  HABIT: '每周 14 小时',
  MATERIAL: '第一章 函数与极限\n第二章 导数与微分\n第三章 微分中值定理',
  SUMMARY_CONFIRM: '计划名称改成：考研 · 学科教学数学'
}

export const BASE_LEVEL_TEXT = {
  ZERO: '零基础',
  BASIC: '入门基础',
  INTERMEDIATE: '中等水平',
  ADVANCED: '扎实进阶'
}

/** 目标大类：四类（后端下发 GOAL_TYPE_CHOICE 时优先用后端 options；这里是兜底） */
export const GOAL_TYPE_OPTIONS = [
  { label: '考研',     goalType: 'POSTGRAD', hint: '目标院校 / 专业 + 初试科目' },
  { label: '考公',     goalType: 'CIVIL',    hint: '国考 / 省考 / 选调' },
  { label: '资格证书', goalType: 'CERT',     hint: '教资 / 四六级 / 普通话 / 计算机二级 / 法考' },
  { label: '其他学习目标', goalType: 'OTHER', hint: '技能练习 / 自我提升' }
]

/** stage → 步骤号（1..7），原型 7 步与后端 10+ 阶段合并 */
export const STAGE_TO_STEP = {
  IDLE: 1,
  GOAL_TYPE: 1,
  GOAL_DETAIL: 2,
  SUBJECT_INFER: 3,
  EXAM_PROFILE: 3,
  SUBJECT_CONFIRM: 3,
  DEADLINE: 4,
  HABIT: 4,
  ASSESS: 5,
  MATERIAL: 6,
  SUMMARY_CONFIRM: 7,
  GENERATING: 7
}

/**
 * 7 步进度表：slots 用于判定“这一步的必填项是否齐”，
 * 阶段越过但槽位空（例如 MATERIAL 跳过）显示为 done + “已跳过”。
 */
export const STEPS = [
  { no: 1, title: '目标类型', activeHint: '选择最接近的一类', slots: ['goalType'] },
  { no: 2, title: '目标详情', activeHint: '描述越具体，科目建议越准', slots: ['title'] },
  { no: 3, title: '确认备考科目', activeHint: '可添加、删除或修改', slots: ['subjects'] },
  { no: 4, title: '考试日期与学习习惯', activeHint: '填具体日期，确认后生效', slots: ['deadline', 'weeklyHours'] },
  { no: 5, title: '基础水平评估', activeHint: '影响任务粒度与节奏', slots: ['baseLevel'] },
  { no: 6, title: '教材目录（可跳过）', activeHint: '粘贴考纲或目录，也可跳过', slots: [], optionalSlot: 'referenceMaterial' },
  { no: 7, title: '核对计划摘要', activeHint: '确认无误后生成', slots: [] }
]

export const currentStep = stage => STAGE_TO_STEP[stage] || 1

/**
 * 某一步的展示状态：done（已完成 ✓）/ skipped（已越过但没填，✓ 但副文案「已跳过」）/
 * active（进行中，显示步号）/ todo（未到）
 */
export function stepState(step, stage, slots) {
  const cur = currentStep(stage)
  if (step.no === cur) return stage === 'GENERATING' ? 'done' : 'active'
  if (step.no > cur) return 'todo'
  if (!step.slots.every(k => hasSlot(slots, k))) return 'skipped'
  if (step.optionalSlot && !hasSlot(slots, step.optionalSlot)) return 'skipped'
  return 'done'
}

/** 进度条百分比：已完成步数 + 当前步算半格 */
export function progressPercent(stage, slots) {
  if (stage === 'GENERATING') return 100
  const cur = currentStep(stage)
  const done = STEPS.filter(s => s.no < cur && s.slots.every(k => hasSlot(slots, k))).length
  const half = stage === 'IDLE' ? 0 : 0.5
  return Math.max(6, Math.min(100, Math.round(((done + half) / STEPS.length) * 100)))
}

/** 右栏槽位面板 + 方案卡行（顺序：目标 → EXAM 维度 → 科目 → 时间 → 基础） */
export function slotRows(slots = {}) {
  const s = slots || {}
  const goalTypeText = s.goalTypeLabel || ''
  const examLike = s.goalType === 'EXAM' || s.goalType === 'CERT'
  const rows = [
    { key: 'title', label: '计划名称', value: s.title || '', empty: '待生成' },
    { key: 'goalType', label: '目标类型', value: goalTypeText, empty: '待选择' }
  ]
  if (examLike) {
    rows.push(
      { key: 'stage', label: '学段', value: s.stage || '', empty: '待选择' },
      { key: 'examScope', label: '备考段', value: s.examScope || '', empty: '待选择' },
      { key: 'passedSubjects', label: '已过科目', value: s.passedSubjects || '无', empty: '待确认' },
      { key: 'intensity', label: '目标强度', value: s.intensity || '', empty: '待选择' },
      { key: 'moduleDiagnosis', label: '分模块自评', value: diagnosisSummary(s.moduleDiagnosis), empty: '未做（可跳过）' }
    )
  }
  rows.push(
    {
      key: 'subjects',
      label: '备考科目',
      value: Array.isArray(s.subjects) && s.subjects.length ? s.subjects.join(' / ') : '',
      empty: '待确认'
    },
    { key: 'deadline', label: '考试日期', value: s.deadline ? formatDeadline(s.deadline) : '', empty: '待填写' },
    { key: 'weeklyHours', label: '每周投入', value: Number(s.weeklyHours) > 0 ? `${s.weeklyHours} 小时/周` : '', empty: '待填写' },
    { key: 'baseLevel', label: '基础水平', value: BASE_LEVEL_TEXT[s.baseLevel] || '', empty: s.baseLevelSkipped ? '已跳过' : '待填写' }
  )
  if (s.practiceFrequency) {
    rows.push({ key: 'practiceFrequency', label: '练习频率', value: s.practiceFrequency, empty: '' })
  }
  return rows
}

/** 诊断自评摘要：最多展示 3 项，其余折叠为计数 */
function diagnosisSummary(text) {
  if (!text) return ''
  const items = String(text).split(/[,，;；\n]+/).map((x) => x.trim()).filter(Boolean)
  if (!items.length) return ''
  if (items.length <= 3) return items.join('；')
  return `${items.slice(0, 3).join('；')} 等 ${items.length} 项`
}

/**
 * 服务端未下发 view 时的兜底控件。
 * 与后端的 control 闭集保持一致。
 */
export const FALLBACK_VIEW = {
  IDLE: { control: 'GOAL_TYPE_CHOICE', multi: false, options: GOAL_TYPE_OPTIONS },
  GOAL_TYPE: { control: 'GOAL_TYPE_CHOICE', multi: false, options: GOAL_TYPE_OPTIONS },
  GOAL_DETAIL: { control: 'NONE' },
  SUBJECT_INFER: { control: 'NONE', busy: true },
  EXAM_PROFILE: { control: 'EXAM_PROFILE_INPUT' },
  SUBJECT_CONFIRM: { control: 'SUBJECT_EDITOR' },
  DEADLINE: { control: 'DATE_PICKER' },
  HABIT: { control: 'NUMBER', unit: '小时/周', min: 0.5, max: 70, step: 0.5, options: [8, 14, 21] },
  ASSESS: {
    control: 'CHOICE_LIST',
    options: [
      { value: 'ZERO', label: '零基础', hint: '从未系统学过，需要从概念讲起' },
      { value: 'BASIC', label: '入门基础', hint: '了解大框架，题目做得不多' },
      { value: 'INTERMEDIATE', label: '中等水平', hint: '基础题稳定，难题不稳' },
      { value: 'ADVANCED', label: '扎实进阶', hint: '主要补薄弱环节与提速' }
    ]
  },
  MATERIAL: { control: 'TEXTAREA', maxLength: 5000, allowSkip: true },
  SUMMARY_CONFIRM: { control: 'SUMMARY' },
  GENERATING: { control: 'NONE' }
}

const CONTROL_SET = [
  'GOAL_TYPE_CHOICE', 'GOAL_TYPE_SUGGEST',
  'EXAM_PROFILE_INPUT', 'EXAM_PROFILE_CONFIRM',
  'CHIPS', 'CHOICE_LIST', 'SUBJECT_EDITOR', 'DATE_PICKER', 'NUMBER', 'TEXTAREA', 'SUMMARY', 'NONE'
]

/** 未知 control 一律降级为 NONE，避免后端加枚举时前端白屏 */
export function normalizeView(view, stage) {
  const fallback = FALLBACK_VIEW[stage] || null
  if (!view || !CONTROL_SET.includes(view.control)) return fallback
  return view
}

/** 目标类型映射：四类新值优先，兼容旧 EXAM/SKILL */
export function resolveGoalType(option = {}) {
  if (['POSTGRAD', 'CIVIL', 'CERT', 'OTHER'].includes(option.goalType)) return option.goalType
  if (['POSTGRAD', 'CIVIL', 'CERT', 'OTHER'].includes(option.value)) return option.value
  // 兼容旧值：把 EXAM/SKILL 按 label 细化
  if (option.goalType === 'EXAM' || option.value === 'EXAM') {
    const label = String(option.label || '')
    if (/考研|硕士|保研/.test(label)) return 'POSTGRAD'
    if (/考公|考编|公务员|选调/.test(label)) return 'CIVIL'
    if (/教资|四六级|普通话|计算机二级|软考|法考|证书/.test(label)) return 'CERT'
    return 'CERT'
  }
  if (option.goalType === 'SKILL' || option.value === 'SKILL') return 'OTHER'
  const label = String(option.label || '')
  return /考研|考公|升学|考试/.test(label) ? 'POSTGRAD' : 'OTHER'
}
