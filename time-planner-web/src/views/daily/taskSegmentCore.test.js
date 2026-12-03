/**
 * 分段展示与交互纯逻辑单测：node --test src/views/daily/taskSegmentCore.test.js
 *
 * 覆盖卡片「N 段 · 已完成 M」标签、分段进度条、菜单动态切换、
 * 分段勾选互斥、进度卡分钟累加（规格 §1：已拆分按已完成分段累加）。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import {
  SEGMENT_STATUS_DONE,
  SEGMENT_STATUS_TODO,
  buildSegmentCheckPayload,
  canEditEstMinutes,
  canShorten,
  completedMinutes,
  formatSegmentMinutes,
  hasSegments,
  menuState,
  nextSegmentStatus,
  plannedMinutes,
  segmentDoneCount,
  segmentLocked,
  segmentMinutesSum,
  segmentProgressPercent,
  totalSegments
} from './taskSegmentCore.js'

const seg = (id, estMinutes, status) => ({
  id,
  seq: id,
  estMinutes,
  status,
  completedAt: status === SEGMENT_STATUS_DONE ? '2026-12-03T10:00:00' : null
})

const plainTask = overrides => ({ id: 1, title: '写论文', estMinutes: 30, status: 'TODO', ...overrides })
const splitTask = overrides => ({
  id: 2,
  title: '高数刷题',
  estMinutes: 60,
  status: 'TODO',
  segments: [
    seg(1, 20, SEGMENT_STATUS_DONE),
    seg(2, 40, SEGMENT_STATUS_TODO)
  ],
  ...overrides
})

test('hasSegments：无 segments / 空数组都视为未拆分', () => {
  assert.equal(hasSegments(undefined), false)
  assert.equal(hasSegments(null), false)
  assert.equal(hasSegments({}), false)
  assert.equal(hasSegments({ segments: [] }), false)
  assert.equal(hasSegments({ segments: [seg(1, 20, SEGMENT_STATUS_TODO)] }), true)
})

test('totalSegments / segmentDoneCount：未拆分都返回 0', () => {
  assert.equal(totalSegments(plainTask()), 0)
  assert.equal(segmentDoneCount(plainTask()), 0)
})

test('totalSegments / segmentDoneCount：已拆分按状态统计', () => {
  const task = splitTask()
  assert.equal(totalSegments(task), 2)
  assert.equal(segmentDoneCount(task), 1)
})

test('segmentProgressPercent：整数百分比', () => {
  assert.equal(segmentProgressPercent(splitTask()), 50)
  assert.equal(
    segmentProgressPercent(
      splitTask({
        segments: [seg(1, 10, SEGMENT_STATUS_DONE), seg(2, 10, SEGMENT_STATUS_TODO), seg(3, 10, SEGMENT_STATUS_TODO)]
      })
    ),
    33
  )
  assert.equal(
    segmentProgressPercent(
      splitTask({ segments: [seg(1, 30, SEGMENT_STATUS_DONE), seg(2, 30, SEGMENT_STATUS_DONE)] })
    ),
    100
  )
  assert.equal(segmentProgressPercent(plainTask()), 0)
})

test('segmentMinutesSum：分段分钟求和', () => {
  assert.equal(segmentMinutesSum(splitTask()), 60)
  assert.equal(segmentMinutesSum(plainTask()), 0)
})

test('formatSegmentMinutes：已拆分显示「已做 N/M 段」', () => {
  assert.equal(formatSegmentMinutes(splitTask()), '已做 1/2 段 · 60 分钟')
})

test('formatSegmentMinutes：未拆分显示目标分钟', () => {
  assert.equal(formatSegmentMinutes(plainTask()), '目标 30 分钟')
  assert.equal(formatSegmentMinutes(plainTask({ estMinutes: null })), '目标 0 分钟')
})

test('plannedMinutes：任务计划总分钟', () => {
  assert.equal(plannedMinutes(plainTask()), 30)
  assert.equal(plannedMinutes(plainTask({ estMinutes: null })), 0)
})

test('completedMinutes：未拆分任务只有 DONE 才计入', () => {
  assert.equal(completedMinutes(plainTask()), 0)
  assert.equal(completedMinutes(plainTask({ status: 'DONE' })), 30)
  assert.equal(completedMinutes(plainTask({ status: 'SKIPPED' })), 0)
})

test('completedMinutes：已拆分任务按已完成分段累加（规格 §1）', () => {
  // 主任务仍是 TODO，只完成了 20 分钟那段
  assert.equal(completedMinutes(splitTask()), 20)
  assert.equal(
    completedMinutes(
      splitTask({ segments: [seg(1, 20, SEGMENT_STATUS_DONE), seg(2, 40, SEGMENT_STATUS_DONE)] })
    ),
    60
  )
  assert.equal(
    completedMinutes(
      splitTask({ segments: [seg(1, 20, SEGMENT_STATUS_TODO), seg(2, 40, SEGMENT_STATUS_TODO)] })
    ),
    0
  )
})

test('canEditEstMinutes：已拆分禁止改总时长', () => {
  assert.equal(canEditEstMinutes(plainTask()), true)
  assert.equal(canEditEstMinutes(splitTask()), false)
})

test('canShorten：已拆分不可缩短（后端 1013）', () => {
  assert.equal(canShorten(plainTask()), true)
  assert.equal(canShorten(splitTask()), false)
})

test('segmentLocked：跳过任务的分段勾选需禁用', () => {
  assert.equal(segmentLocked(plainTask({ status: 'SKIPPED' })), true)
  assert.equal(segmentLocked(plainTask()), false)
  assert.equal(segmentLocked(splitTask({ status: 'DONE' })), false)
})

test('nextSegmentStatus：DONE ⇄ TODO 互斥', () => {
  assert.equal(nextSegmentStatus(seg(1, 20, SEGMENT_STATUS_TODO)), SEGMENT_STATUS_DONE)
  assert.equal(nextSegmentStatus(seg(1, 20, SEGMENT_STATUS_DONE)), SEGMENT_STATUS_TODO)
  assert.equal(nextSegmentStatus(null), SEGMENT_STATUS_DONE)
})

test('buildSegmentCheckPayload：带上主任务与分段 ID', () => {
  const task = splitTask()
  assert.deepEqual(buildSegmentCheckPayload(task, task.segments[1]), {
    taskId: 2,
    segmentId: 2,
    status: SEGMENT_STATUS_DONE
  })
  assert.deepEqual(buildSegmentCheckPayload(task, task.segments[0]), {
    taskId: 2,
    segmentId: 1,
    status: SEGMENT_STATUS_TODO
  })
})

test('menuState：跳过 / 完成 优先于拆分状态', () => {
  assert.equal(menuState(splitTask({ status: 'SKIPPED' })), 'RESTORE')
  assert.equal(menuState(splitTask({ status: 'DONE' })), 'RECORD')
})

test('menuState：待办的已拆分任务走调整/取消拆分分支', () => {
  assert.equal(menuState(splitTask()), 'SEGMENTED')
})

test('menuState：待办的未拆分任务走拆分/缩短分支', () => {
  assert.equal(menuState(plainTask()), 'PLAIN')
})
