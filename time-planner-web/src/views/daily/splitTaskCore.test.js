/**
 * 拆分弹窗纯逻辑单测：node --test src/views/daily/splitTaskCore.test.js
 *
 * 覆盖规格里「分段由用户自由控制」的硬要求：
 * ① 段数 2–10、每段 ≥10、合计必须等于任务总时长（与后端 1013 同口径）；
 * ② 均分只是快捷填值，不存在锁定，任意非均分组合都合法；
 * ③ 合计不一致时 canSubmitSplit 为 false（前端直接禁用确认按钮）。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import {
  FALLBACK_TOTAL_MINUTES,
  MAX_SEGMENTS,
  MIN_SEGMENT_MINUTES,
  MIN_SEGMENTS,
  buildDefaultSegments,
  canSubmitSplit,
  clampSegmentMinutes,
  createSplitDraft,
  evenSplitMinutes,
  normalizeTotal,
  splitDiff,
  sumMinutes,
  validateSegments
} from './splitTaskCore.js'

const validateTotal = (segments, total) => {
  const result = validateSegments(segments, total)
  return result && result.code
}

test('常量与后端保持一致：2–10 段、每段 ≥10', () => {
  assert.equal(MIN_SEGMENTS, 2)
  assert.equal(MAX_SEGMENTS, 10)
  assert.equal(MIN_SEGMENT_MINUTES, 10)
})

test('normalizeTotal：非法或缺失时长回退兜底值', () => {
  assert.equal(normalizeTotal(60), 60)
  assert.equal(normalizeTotal('45'), 45)
  assert.equal(normalizeTotal(12.7), 12)
  assert.equal(normalizeTotal(null), FALLBACK_TOTAL_MINUTES)
  assert.equal(normalizeTotal(undefined), FALLBACK_TOTAL_MINUTES)
  assert.equal(normalizeTotal(0), FALLBACK_TOTAL_MINUTES)
  assert.equal(normalizeTotal(-5), FALLBACK_TOTAL_MINUTES)
})

test('sumMinutes：空值与非法项按 0 计', () => {
  assert.equal(sumMinutes([20, 40]), 60)
  assert.equal(sumMinutes(['20', '40']), 60)
  assert.equal(sumMinutes([20, null]), 20)
  assert.equal(sumMinutes([]), 0)
  assert.equal(sumMinutes(null), 0)
})

test('clampSegmentMinutes：低于 10 一律收敛到 10，小数向下取整', () => {
  assert.equal(clampSegmentMinutes(5), 10)
  assert.equal(clampSegmentMinutes(0), 10)
  assert.equal(clampSegmentMinutes(-3), 10)
  assert.equal(clampSegmentMinutes('abc'), 10)
  assert.equal(clampSegmentMinutes(10), 10)
  assert.equal(clampSegmentMinutes(25.9), 25)
})

test('buildDefaultSegments：默认两段且合计恒等于总时长', () => {
  assert.deepEqual(buildDefaultSegments(60), [30, 30])
  assert.deepEqual(buildDefaultSegments(41), [21, 20])
  assert.deepEqual(buildDefaultSegments(20), [10, 10])
  for (const total of [20, 25, 41, 60, 100, 150]) {
    assert.equal(sumMinutes(buildDefaultSegments(total)), total)
  }
})

test('evenSplitMinutes：能整除时每段相等', () => {
  assert.deepEqual(evenSplitMinutes(60, 2), [30, 30])
  assert.deepEqual(evenSplitMinutes(60, 3), [20, 20, 20])
  assert.deepEqual(evenSplitMinutes(100, 10), [10, 10, 10, 10, 10, 10, 10, 10, 10, 10])
})

test('evenSplitMinutes：不能整除时把余数补给第一段且合计不变', () => {
  const parts = evenSplitMinutes(50, 3)
  assert.deepEqual(parts, [18, 16, 16])
  assert.equal(sumMinutes(parts), 50)
})

test('evenSplitMinutes：均分后每段仍满足 ≥10', () => {
  const parts = evenSplitMinutes(95, 10)
  assert.ok(parts === null, '95 分钟分 10 段必然出现 <10 的段，应返回 null')
})

test('evenSplitMinutes：段数越界或每段不足 10 时返回 null', () => {
  assert.equal(evenSplitMinutes(60, 1), null)
  assert.equal(evenSplitMinutes(60, 11), null)
  assert.equal(evenSplitMinutes(60, 2.5), null)
  assert.equal(evenSplitMinutes(15, 2), null, '15 分钟无法拆成两段 ≥10')
})

test('evenSplitMinutes：结果只是普通数组，用户可继续自由改写', () => {
  const parts = evenSplitMinutes(60, 2)
  parts[0] = 15
  parts[1] = 45
  assert.deepEqual(parts, [15, 45])
  // 改写后的非均分组合依旧合法
  assert.equal(validateSegments(parts, 60), null)
})

test('splitDiff：正数表示还差、负数表示超出', () => {
  assert.equal(splitDiff([20, 20], 60), 20)
  assert.equal(splitDiff([40, 40], 60), -20)
  assert.equal(splitDiff([30, 30], 60), 0)
})

test('validateSegments：合法拆分返回 null（含任意非均分组合）', () => {
  assert.equal(validateSegments([30, 30], 60), null)
  assert.equal(validateSegments([15, 45], 60), null, '不均分也必须合法，不能限制成只能均分')
  assert.equal(validateSegments([10, 20, 30], 60), null)
  assert.equal(validateSegments([10, 10], 20), null, '恰好两段各 10 分钟是下界')
  assert.equal(
    validateSegments([10, 10, 10, 10, 10, 10, 10, 10, 10, 10], 100),
    null,
    '10 段是上界，应合法'
  )
})

test('validateSegments：段数少于 2', () => {
  assert.equal(validateTotal([], 60), 'SEGMENT_COUNT_LOW')
  assert.equal(validateTotal([60], 60), 'SEGMENT_COUNT_LOW')
})

test('validateSegments：段数超过 10', () => {
  const eleven = Array.from({ length: 11 }, () => 10)
  assert.equal(validateTotal(eleven, 110), 'SEGMENT_COUNT_HIGH')
})

test('validateSegments：任一段小于 10 分钟', () => {
  assert.equal(validateTotal([5, 55], 60), 'SEGMENT_MIN')
  assert.equal(validateTotal([60, 0], 60), 'SEGMENT_MIN')
  assert.equal(validateTotal([10, 'x'], 60), 'SEGMENT_MIN')
})

test('validateSegments：任务总时长不足 20 分钟', () => {
  assert.equal(validateTotal([10, 10], 15), 'TOTAL_MIN')
})

test('validateSegments：合计不等于任务总时长', () => {
  assert.equal(validateTotal([20, 20], 60), 'SUM_MISMATCH')
  assert.equal(validateTotal([30, 40], 60), 'SUM_MISMATCH')
  assert.equal(validateTotal([10, 20, 20], 60), 'SUM_MISMATCH')
})

test('validateSegments：错误信息带上差额便于提示用户', () => {
  const result = validateSegments([20, 20], 60)
  assert.match(result.message, /40/)
  assert.match(result.message, /60/)
})

test('canSubmitSplit：合计不一致时确认按钮必须禁用', () => {
  assert.equal(canSubmitSplit([30, 30], 60), true)
  assert.equal(canSubmitSplit([20, 20], 60), false)
  assert.equal(canSubmitSplit([5, 55], 60), false)
  assert.equal(canSubmitSplit([60], 60), false)
})

test('createSplitDraft：普通拆分给两段均分初值', () => {
  const draft = createSplitDraft({ id: 1, estMinutes: 60 }, null)
  assert.equal(draft.adjusting, false)
  assert.deepEqual(draft.segments, [30, 30])
})

test('createSplitDraft：estMinutes 缺失时按兜底时长给初值', () => {
  const draft = createSplitDraft({ id: 1 }, null)
  assert.deepEqual(draft.segments, buildDefaultSegments(FALLBACK_TOTAL_MINUTES))
})

test('createSplitDraft：传入现有分段即进入调整模式并原样载入', () => {
  const draft = createSplitDraft({ id: 1, estMinutes: 60 }, [25, 35])
  assert.equal(draft.adjusting, true)
  assert.deepEqual(draft.segments, [25, 35])
  // 载入后依旧可以改成别的分配
  draft.segments[0] = 40
  draft.segments[1] = 20
  assert.equal(validateSegments(draft.segments, 60), null)
})

test('createSplitDraft：空数组不算调整模式', () => {
  const draft = createSplitDraft({ id: 1, estMinutes: 60 }, [])
  assert.equal(draft.adjusting, false)
  assert.deepEqual(draft.segments, [30, 30])
})
