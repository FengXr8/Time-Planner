/**
 * 对话层纯函数单测：node --test src/views/plan/chat/chatSessionCore.test.js
 * 覆盖《模块D-对话层前端设计方案》§9 验收清单里的两条硬要求：
 * ① routeByPlanStatus 全分支；② applySnapshot(mergeSnapshot) 的替换/幂等语义。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import {
  composerMode,
  emptySnapshot,
  formatDeadline,
  hasSlot,
  mergeSnapshot,
  routeByPlanStatus,
  validateRequiredSlots
} from './chatSessionCore.js'
import { progressPercent, resolveGoalType, stepState, STEPS } from './chatText.js'

test('routeByPlanStatus：收集期一律留在对话页', () => {
  assert.equal(routeByPlanStatus({ status: 'OPEN', stage: 'HABIT', planStatus: null }), 'CHAT')
  assert.equal(routeByPlanStatus({ status: 'OPEN', stage: 'SUMMARY_CONFIRM' }), 'CHAT')
})

test('routeByPlanStatus：已提交但计划未落库 → 继续轮询', () => {
  assert.equal(routeByPlanStatus({ status: 'GENERATING', stage: 'GENERATING', planStatus: null }), 'POLLING')
  assert.equal(routeByPlanStatus({ status: 'GENERATING', stage: 'GENERATING', planStatus: 'GENERATING' }), 'POLLING')
})

test('routeByPlanStatus：DRAFT/FAILED/终态三分支', () => {
  assert.equal(routeByPlanStatus({ status: 'GENERATING', stage: 'GENERATING', planStatus: 'DRAFT' }), 'PREVIEW')
  assert.equal(routeByPlanStatus({ status: 'GENERATING', stage: 'GENERATING', planStatus: 'FAILED' }), 'RETRY')
  for (const planStatus of ['CONFIRMED', 'PAUSED', 'COMPLETED']) {
    assert.equal(routeByPlanStatus({ status: 'GENERATING', stage: 'GENERATING', planStatus }), 'TO_LIST')
  }
})

test('routeByPlanStatus：CLOSED 优先于 planStatus（生成完成也不跳走）', () => {
  assert.equal(routeByPlanStatus({ status: 'CLOSED', stage: 'GENERATING', planStatus: 'DRAFT' }), 'CHAT')
})

test('mergeSnapshot：整体替换消息与槽位，不留旧值', () => {
  const prev = { ...emptySnapshot(), sessionId: 7, messages: [{ id: 1, role: 'AGENT', content: 'a' }], slots: { _v: 1, goalType: 'EXAM' } }
  const next = mergeSnapshot(prev, {
    sessionId: 7,
    stage: 'GOAL_DETAIL',
    slots: { _v: 1, goalType: 'EXAM', title: '考研' },
    messages: [
      { id: 1, role: 'AGENT', content: 'a' },
      { id: 2, role: 'USER', content: 'b' },
      { id: 3, role: 'AGENT', content: 'c' }
    ],
    version: 2
  })
  assert.equal(next.messages.length, 3)
  assert.equal(next.slots.title, '考研')
  assert.equal(next.version, 2)
  assert.equal(prev.messages.length, 1, '纯函数不得就地改旧快照')
})

test('mergeSnapshot：幂等重放同一份快照结果不变', () => {
  const data = { sessionId: 9, stage: 'DEADLINE', slots: { _v: 1, deadline: '2027-12-20' }, messages: [{ id: 1 }], version: 4 }
  const once = mergeSnapshot(emptySnapshot(), data)
  const twice = mergeSnapshot(once, data)
  assert.deepEqual(twice, once)
})

test('mergeSnapshot：本次未下发的字段保留，pendingConfirm 缺省即清空', () => {
  const prev = { ...emptySnapshot(), version: 3, planId: 11, pendingConfirm: { kind: 'DEADLINE', value: '2027-12-20' } }
  const next = mergeSnapshot(prev, { stage: 'HABIT' })
  assert.equal(next.version, 3, 'undefined 视为未下发')
  assert.equal(next.planId, 11)
  assert.equal(next.pendingConfirm, null, '日期确认卡接受后必须消失')
})

test('mergeSnapshot：空消息数组视为清空，字段缺省才沿用历史', () => {
  const prev = { ...emptySnapshot(), messages: [{ id: 1 }] }
  assert.equal(mergeSnapshot(prev, { messages: [] }).messages.length, 0)
  assert.equal(mergeSnapshot(prev, {}).messages.length, 1)
})

test('validateRequiredSlots：六项必填与 hasSlot 口径', () => {
  assert.deepEqual(validateRequiredSlots({}), ['goalType', 'title', 'subjects', 'deadline', 'weeklyHours', 'baseLevel'])
  const full = {
    goalType: 'EXAM', title: '考研 · 学科教学数学', subjects: ['政治'],
    deadline: '2027-12-20', weeklyHours: 14, baseLevel: 'BASIC'
  }
  assert.deepEqual(validateRequiredSlots(full), [])
  assert.equal(hasSlot({ subjects: [] }, 'subjects'), false)
  assert.equal(hasSlot({ weeklyHours: 0 }, 'weeklyHours'), false)
  assert.equal(hasSlot({ title: '  ' }, 'title'), false)
})

test('composerMode：CLOSED / GENERATING / 30 轮三态', () => {
  assert.equal(composerMode({ status: 'OPEN', stage: 'HABIT', msgCount: 0 }), 'TEXT')
  assert.equal(composerMode({ status: 'OPEN', stage: 'HABIT', msgCount: 30 }), 'LOCKED')
  assert.equal(composerMode({ status: 'GENERATING', stage: 'GENERATING', msgCount: 5 }), 'HIDDEN')
  assert.equal(composerMode({ status: 'CLOSED', stage: 'HABIT', msgCount: 5 }), 'HIDDEN')
})

test('formatDeadline：常见格式统一为中文日期', () => {
  assert.equal(formatDeadline('2027-12-20'), '2027年12月20日')
  assert.equal(formatDeadline('2027/12/20'), '2027年12月20日')
  assert.equal(formatDeadline('2027-12-20 00:00:00'), '2027年12月20日')
  assert.equal(formatDeadline('待填写'), '待填写')
  assert.equal(formatDeadline(''), '')
})

test('progressPercent 与 stepState：7 步推进与跳过', () => {
  assert.equal(progressPercent('GENERATING', {}), 100)
  assert.ok(progressPercent('GOAL_TYPE', { goalType: 'EXAM' }) < progressPercent('ASSESS', { goalType: 'EXAM' }))
  const slots = { goalType: 'EXAM', title: 't', subjects: ['a'], deadline: '2027-12-20', weeklyHours: 8 }
  assert.equal(stepState(STEPS[0], 'ASSESS', slots), 'done')
  assert.equal(stepState(STEPS[4], 'ASSESS', slots), 'active')
  assert.equal(stepState(STEPS[5], 'SUMMARY_CONFIRM', slots), 'skipped', '跳过教材目录显示已跳过')
  assert.equal(stepState(STEPS[5], 'SUMMARY_CONFIRM', { ...slots, referenceMaterial: '第一章' }), 'done')
  assert.equal(stepState(STEPS[6], 'ASSESS', slots), 'todo')
})

test('resolveGoalType：目标 chip 归到 EXAM/SKILL，选项互不重复', () => {
  assert.equal(resolveGoalType({ label: '升学考试' }), 'EXAM')
  assert.equal(resolveGoalType({ label: '考公 / 考编' }), 'EXAM')
  assert.equal(resolveGoalType({ label: '四六级 / 语言考试' }), 'EXAM')
  assert.equal(resolveGoalType({ label: '资格证书' }), 'SKILL')
  assert.equal(resolveGoalType({ label: '其他学习目标' }), 'SKILL')
  assert.equal(resolveGoalType({ label: '其他学习目标', goalType: 'SKILL' }), 'SKILL')
})
