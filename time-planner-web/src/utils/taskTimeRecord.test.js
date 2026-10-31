import test from 'node:test'
import assert from 'node:assert/strict'
import {
  hhmm,
  endAfter,
  buildRecordNote,
  parseTaskId,
  createRecordDraft,
  createEditDraft,
  validateRecordForm,
  buildTimeBlockPayload
} from './taskTimeRecord.js'

const TODAY = '2026-10-30'
const NOW = new Date(2026, 9, 30, 11, 5)
const CATEGORIES = [{ id: 43, name: '学习' }]

const makeTask = overrides => ({
  id: 1,
  taskDate: TODAY,
  title: '高数第三章',
  estMinutes: 60,
  completedAt: null,
  ...overrides
})

test('hhmm 补零到两位', () => {
  assert.equal(hhmm(new Date(2026, 9, 30, 9, 5)), '09:05')
  assert.equal(hhmm(new Date(2026, 9, 30, 0, 0)), '00:00')
  assert.equal(hhmm(new Date(2026, 9, 30, 23, 59)), '23:59')
})

test('endAfter 正常相加', () => {
  assert.equal(endAfter('09:00', 60), '10:00')
  assert.equal(endAfter('10:00', 0), '10:00')
})

test('endAfter 分钟进位', () => {
  assert.equal(endAfter('09:50', 20), '10:10')
})

test('endAfter 超过 23:59 截断', () => {
  assert.equal(endAfter('23:50', 60), '23:59')
  assert.equal(endAfter('23:59', 1), '23:59')
  assert.equal(endAfter('00:00', 1440), '23:59')
})

test('补记备注不含任务 ID 且总长不超过 200', () => {
  assert.equal(buildRecordNote('高数第三章'), '打卡补记：高数第三章')
  assert.equal(buildRecordNote('x'.repeat(300)).length, 200)
})

test('parseTaskId 从 source 解析任务 ID', () => {
  assert.equal(parseTaskId('task:29'), 29)
  assert.equal(parseTaskId('task:1'), 1)
  assert.equal(parseTaskId('manual'), null)
  assert.equal(parseTaskId('task:'), null)
  assert.equal(parseTaskId(''), null)
  assert.equal(parseTaskId(null), null)
})

test('预填沿用 completedAt（同日）', () => {
  const draft = createRecordDraft(
    makeTask({ completedAt: '2026-10-30T19:52:13' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.date, TODAY)
  assert.equal(draft.categoryId, 43)
  assert.equal(draft.note, '高数第三章')
})

test('预填兼容空格分隔的 completedAt', () => {
  const now = new Date(2026, 9, 30, 20, 0)
  const draft = createRecordDraft(
    makeTask({ completedAt: '2026-10-30 19:52:00' }),
    CATEGORIES,
    TODAY,
    now
  )
  assert.equal(draft.startTime, '19:52')
})

test('当天补记结束时间不晚于当前时刻', () => {
  const now = new Date(2026, 9, 30, 19, 55)
  const draft = createRecordDraft(
    makeTask({ completedAt: '2026-10-30T19:52:13' }),
    CATEGORIES,
    TODAY,
    now
  )
  assert.equal(draft.startTime, '19:52')
  assert.equal(draft.endTime, '19:55')
})

test('完成与当前时刻同分钟时开始时间往前推一分钟', () => {
  const now = new Date(2026, 9, 30, 19, 52, 55)
  const draft = createRecordDraft(
    makeTask({ completedAt: '2026-10-30T19:52:13', estMinutes: 30 }),
    CATEGORIES,
    TODAY,
    now
  )
  assert.equal(draft.endTime, '19:52')
  assert.equal(draft.startTime, '19:51')
})

test('历史任务补记落到今天并截断到当前时刻', () => {
  const draft = createRecordDraft(
    makeTask({ taskDate: '2026-10-28', completedAt: '2026-10-28T20:00:00' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.date, TODAY)
  assert.equal(draft.startTime, '11:04')
  assert.equal(draft.endTime, '11:05')
})

test('completedAt 与任务日期不同日则回退当前时刻（当天）', () => {
  const draft = createRecordDraft(
    makeTask({ completedAt: '2026-10-29T19:52:13' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.startTime, '11:04')
  assert.equal(draft.endTime, '11:05')
})

test('无 completedAt 且当天用当前时刻', () => {
  const draft = createRecordDraft(makeTask(), CATEGORIES, TODAY, NOW)
  assert.equal(draft.startTime, '11:04')
  assert.equal(draft.endTime, '11:05')
})

test('无 completedAt 且历史日：落到今天当前时刻', () => {
  const draft = createRecordDraft(
    makeTask({ taskDate: '2026-10-28' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.date, TODAY)
  assert.equal(draft.startTime, '11:04')
  assert.equal(draft.endTime, '11:05')
})

test('completedAt 只有日期时回退当前时刻', () => {
  const draft = createRecordDraft(
    makeTask({ completedAt: '2026-10-30', taskDate: '2026-10-28' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.date, TODAY)
  assert.equal(draft.startTime, '11:04')
})

test('未来任务提前打卡：补记日期落到今天', () => {
  const draft = createRecordDraft(
    makeTask({ taskDate: '2026-11-05' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.date, TODAY)
  assert.equal(draft.startTime, '11:04')
  assert.equal(draft.endTime, '11:05')
})

test('estMinutes 为空时按 30 分钟预填', () => {
  const draft = createRecordDraft(
    makeTask({ estMinutes: null, taskDate: '2026-10-28', completedAt: '2026-10-28T19:52:00' }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.date, TODAY)
  assert.equal(draft.endTime, '11:05')
})

test('分类为空时 categoryId 为 null', () => {
  const draft = createRecordDraft(makeTask(), [], TODAY, NOW)
  assert.equal(draft.categoryId, null)
})

test('备注内容截断到 200 字', () => {
  const draft = createRecordDraft(
    makeTask({ title: 'x'.repeat(300) }),
    CATEGORIES,
    TODAY,
    NOW
  )
  assert.equal(draft.note.length, 200)
})

test('编辑草稿：从时间块回填并去掉备注前缀', () => {
  const draft = createEditDraft({
    id: 11,
    categoryId: 43,
    startTime: '2026-10-30T19:52:00',
    endTime: '2026-10-30T20:22:00',
    note: '打卡补记：测试任务',
    source: 'task:10'
  })
  assert.deepEqual(draft, {
    categoryId: 43,
    date: TODAY,
    startTime: '19:52',
    endTime: '20:22',
    note: '测试任务'
  })
})

test('编辑草稿兼容无前缀的备注', () => {
  const draft = createEditDraft({
    id: 11,
    categoryId: 43,
    startTime: '2026-10-30T19:52:00',
    endTime: '2026-10-30T20:22:00',
    note: '测试任务'
  })
  assert.equal(draft.note, '测试任务')
})

test('校验：缺少分类或时间', () => {
  assert.equal(validateRecordForm({ categoryId: null, startTime: '09:00', endTime: '10:00' }, TODAY, NOW), '请填写分类与时间')
  assert.equal(validateRecordForm({ categoryId: 43, startTime: '', endTime: '10:00' }, TODAY, NOW), '请填写分类与时间')
  assert.equal(validateRecordForm({ categoryId: 43, startTime: '09:00', endTime: '' }, TODAY, NOW), '请填写分类与时间')
})

test('校验：结束时间不晚于开始时间', () => {
  assert.equal(validateRecordForm({ categoryId: 43, startTime: '09:00', endTime: '09:00' }, TODAY, NOW), '结束时间需晚于开始时间')
  assert.equal(validateRecordForm({ categoryId: 43, startTime: '10:00', endTime: '09:00' }, TODAY, NOW), '结束时间需晚于开始时间')
})

test('校验：当天补记不能晚于当前时刻', () => {
  const now = new Date(2026, 9, 30, 11, 5)
  assert.equal(validateRecordForm({ categoryId: 43, date: TODAY, startTime: '11:00', endTime: '11:06' }, TODAY, now), '补记时间不能晚于当前时间')
  assert.equal(validateRecordForm({ categoryId: 43, date: TODAY, startTime: '11:00', endTime: '11:05' }, TODAY, now), null)
})

test('校验：未来日期不允许补记', () => {
  assert.equal(validateRecordForm({ categoryId: 43, date: '2026-10-31', startTime: '09:00', endTime: '10:00' }, TODAY, NOW), '补记时间不能晚于当前时间')
})

test('校验：历史日期不受当前时刻限制', () => {
  assert.equal(validateRecordForm({ categoryId: 43, date: '2026-10-28', startTime: '20:00', endTime: '21:00' }, TODAY, NOW), null)
})

test('校验：合法表单返回 null', () => {
  assert.equal(validateRecordForm({ categoryId: 43, date: TODAY, startTime: '09:00', endTime: '10:00' }, TODAY, NOW), null)
})

test('payload 时间格式不带秒且带任务 ID', () => {
  assert.deepEqual(
    buildTimeBlockPayload(
      {
        categoryId: 43,
        date: TODAY,
        startTime: '19:52',
        endTime: '20:52',
        note: '打卡补记：高数第三章'
      },
      12
    ),
    {
      categoryId: 43,
      startTime: '2026-10-30 19:52',
      endTime: '2026-10-30 20:52',
      note: '打卡补记：高数第三章',
      taskId: 12
    }
  )
})

test('payload 缺省 taskId 为 null（普通手工记录）', () => {
  const payload = buildTimeBlockPayload({
    categoryId: 43,
    date: TODAY,
    startTime: '09:00',
    endTime: '10:00',
    note: '自习'
  })
  assert.equal(payload.taskId, null)
})
