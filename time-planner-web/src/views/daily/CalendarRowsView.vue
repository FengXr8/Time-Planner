<template>
  <div class="cal-rows">
    <div class="grid" :style="gridStyle">
      <div class="corner">计划 / 日期</div>
      <div v-for="n in dayCount" :key="'h' + n" class="day-head" :class="{ dim: n % 5 !== 1 && n !== dayCount && n % 5 !== 0 }">
        {{ n }}
      </div>

      <template v-for="row in rows" :key="row.key">
        <div class="row-head">
          <div class="row-title">{{ row.title }}</div>
          <div class="row-sub">
            <template v-if="row.key !== 'manual'">
              {{ row.statusText }}<template v-if="row.deadlineText"> · 截止 {{ row.deadlineText }}</template>
            </template>
            <template v-else>手工添加的任务</template>
          </div>
        </div>
        <div
          v-for="n in dayCount"
          :key="row.key + '-' + n"
          class="day-cell"
          :class="[stateOf(row, n), { today: dateOf(n) === today }]"
          :title="cellTitle(row, n)"
          @click="hasTasks(row, n) && $emit('pick', dateOf(n))"
        />
      </template>
    </div>

    <div class="legend">
      <span><i class="lg done" />全部完成</span>
      <span><i class="lg todo" />部分完成</span>
      <span><i class="lg future" />未来已排</span>
      <span><i class="lg none" />无任务</span>
      <span class="legend-tip">点击有任务的日期查看当日清单</span>
    </div>

    <div v-if="!rows.length" class="empty">本月还没有任何任务</div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import {
  daysInMonth,
  cellState,
  PLAN_STATUS_TEXT,
  pad
} from './calendarUtils'

const props = defineProps({
  days: { type: Array, default: () => [] },
  month: { type: String, required: true },
  today: { type: String, required: true }
})

defineEmits(['pick'])

const dayCount = computed(() => daysInMonth(props.month))

const gridStyle = computed(() => ({
  gridTemplateColumns: `190px repeat(${dayCount.value}, minmax(20px, 1fr))`
}))

const dateOf = n => `${props.month}-${pad(n)}`

/** 行 = 计划（planId 去重，进行中在前）+ 末行「手工任务」（有数据才出现） */
const rows = computed(() => {
  const planMap = new Map()
  const manual = { key: 'manual', title: '手工任务', byDate: new Map() }

  for (const day of props.days) {
    const dateStr = String(day.date)
    for (const t of day.tasks || []) {
      if (t.source === 'PLAN' && t.planId) {
        let row = planMap.get(t.planId)
        if (!row) {
          row = {
            key: 'p' + t.planId,
            title: t.planTitle || '未命名计划',
            status: t.planStatus,
            deadline: t.planDeadline,
            byDate: new Map()
          }
          planMap.set(t.planId, row)
        }
        if (!row.byDate.has(dateStr)) row.byDate.set(dateStr, [])
        row.byDate.get(dateStr).push(t)
      } else {
        if (!manual.byDate.has(dateStr)) manual.byDate.set(dateStr, [])
        manual.byDate.get(dateStr).push(t)
      }
    }
  }

  const ORDER = { CONFIRMED: 0, GENERATING: 1, DRAFT: 1, FAILED: 2, PAUSED: 3, COMPLETED: 4 }
  const list = [...planMap.values()].sort((a, b) => (ORDER[a.status] ?? 9) - (ORDER[b.status] ?? 9))
  if (manual.byDate.size > 0) list.push(manual)

  return list.map(r => ({
    ...r,
    statusText: PLAN_STATUS_TEXT[r.status] || '',
    deadlineText: r.deadline ? String(r.deadline).substring(5) : '',
    doneDays: [...r.byDate.entries()].filter(([, ts]) => ts.every(t => t.status === 'DONE')).length
  }))
})

const stateOf = (row, n) => {
  const dateStr = dateOf(n)
  return cellState(row.byDate.get(dateStr), dateStr, props.today)
}

const hasTasks = (row, n) => (row.byDate.get(dateOf(n))?.length || 0) > 0

function cellTitle(row, n) {
  const tasks = row.byDate.get(dateOf(n))
  if (!tasks?.length) return ''
  return `${dateOf(n)}：${tasks.map(t => t.title).join('、')}`
}
</script>

<style scoped>
.cal-rows {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 16px;
  overflow-x: auto;
}
.grid {
  display: grid;
  gap: 3px;
  min-width: 860px;
}
.corner {
  font-size: 12px;
  color: #909399;
  display: flex;
  align-items: center;
}
.day-head {
  font-size: 10px;
  color: #909399;
  text-align: center;
  line-height: 20px;
}
.day-head.dim {
  color: #c0c4cc;
}
.row-head {
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding-right: 10px;
  min-width: 0;
}
.row-title {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.row-sub {
  font-size: 11px;
  color: #909399;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.day-cell {
  height: 20px;
  border-radius: 4px;
  cursor: default;
  transition: transform 0.1s;
}
.day-cell.done {
  background: #67c23a;
  cursor: pointer;
}
.day-cell.todo {
  background: #e6a23c;
  cursor: pointer;
}
.day-cell.future {
  background: #fff;
  border: 1px dashed #e6a23c;
  cursor: pointer;
}
.day-cell.none {
  background: #f4f4f5;
}
.day-cell.today {
  outline: 2px solid #409eff;
  outline-offset: 1px;
}
.day-cell:hover:not(.none) {
  transform: scale(1.15);
}
.legend {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid #f2f3f5;
  font-size: 12px;
  color: #909399;
}
.legend .lg {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 3px;
  margin-right: 5px;
  vertical-align: -1px;
}
.lg.done {
  background: #67c23a;
}
.lg.todo {
  background: #e6a23c;
}
.lg.future {
  background: #fff;
  border: 1px dashed #e6a23c;
}
.lg.none {
  background: #f4f4f5;
}
.legend-tip {
  margin-left: auto;
}
.empty {
  text-align: center;
  color: #909399;
  padding: 40px 0;
  font-size: 13px;
}
</style>
