<template>
  <div class="load-heat">
    <div v-if="!days.length" class="empty">暂无负荷数据</div>
    <div v-for="week in weeks" :key="week.key" class="week-group">
      <div class="week-head" @click="toggle(week.key)">
        <span class="week-label">
          <el-icon v-if="collapsible" class="arrow" :class="{ folded: collapsed[week.key] }">
            <ArrowRight />
          </el-icon>
          {{ week.label }}
        </span>
        <span class="week-sum">
          {{ week.taskCount }} 个任务 · {{ week.totalMinutes }} / {{ week.capMinutes }} 分钟
        </span>
      </div>
      <div v-show="!collapsed[week.key]" class="days">
        <el-tooltip v-for="d in week.days" :key="d.date" placement="top">
          <template #content>
            {{ d.date }}<br />
            {{ d.taskCount }} 个任务 / {{ d.estMinutes }} 分钟
            <span v-if="d.capMinutes">（容量 {{ d.capMinutes }} 分钟）</span>
          </template>
          <div class="day-item">
            <div class="day-cell" :class="levelOf(d)">
              <span class="day-ratio">{{ ratioText(d) }}</span>
            </div>
            <span class="day-date">{{ shortDate(d.date) }}</span>
          </div>
        </el-tooltip>
      </div>
    </div>

    <div class="legend">
      <span class="legend-item"><i class="dot idle" />空闲</span>
      <span class="legend-item"><i class="dot normal" />&lt; 60%</span>
      <span class="legend-item"><i class="dot high" />60% ~ 100%</span>
      <span class="legend-item"><i class="dot full" />&ge; 100%</span>
    </div>
  </div>
</template>

<script setup>
import { computed, reactive } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'

const props = defineProps({
  /** 天级负荷：[{ date, estMinutes, capMinutes, taskCount, loadRatio }] */
  days: { type: Array, default: () => [] },
  collapsible: { type: Boolean, default: true }
})

const collapsed = reactive({})

const ratioOf = d => {
  if (d.loadRatio != null) return d.loadRatio
  if (!d.capMinutes) return d.estMinutes > 0 ? 1 : 0
  return d.estMinutes / d.capMinutes
}

const levelOf = d => {
  const ratio = ratioOf(d)
  if (ratio >= 1) return 'full'
  if (ratio >= 0.6) return 'high'
  if (ratio > 0) return 'normal'
  return 'idle'
}

const ratioText = d => {
  const ratio = ratioOf(d)
  return ratio > 0 ? `${Math.round(ratio * 100)}%` : '—'
}

const shortDate = d => String(d || '').substring(5)

const mondayOf = dateStr => {
  const date = new Date(`${dateStr}T00:00:00`)
  const day = date.getDay() === 0 ? 7 : date.getDay()
  date.setDate(date.getDate() - day + 1)
  return date
}

const fmt = date => {
  const pad = n => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/** 按 ISO 周（周一为起点）分组，周内按日期升序；周序号从 1 开始 */
const weeks = computed(() => {
  const groups = new Map()
  const sorted = [...props.days].sort((a, b) => String(a.date).localeCompare(String(b.date)))
  for (const day of sorted) {
    const monday = mondayOf(day.date)
    const key = fmt(monday)
    if (!groups.has(key)) {
      const sunday = new Date(monday)
      sunday.setDate(sunday.getDate() + 6)
      const weekIndex = groups.size + 1
      groups.set(key, {
        key,
        label: `第 ${weekIndex} 周 · ${key.substring(5)} ~ ${fmt(sunday).substring(5)}`,
        days: [],
        totalMinutes: 0,
        capMinutes: 0,
        taskCount: 0
      })
    }
    const week = groups.get(key)
    week.days.push(day)
    week.totalMinutes += day.estMinutes || 0
    week.capMinutes += day.capMinutes || 0
    week.taskCount += day.taskCount || 0
  }
  return [...groups.values()]
})

const toggle = key => {
  if (props.collapsible) collapsed[key] = !collapsed[key]
}
</script>

<style scoped>
.load-heat { font-size: 13px; }
.empty { color: #909399; padding: 12px 0; }
.week-group { margin-bottom: 12px; }
.week-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 4px 0;
  cursor: pointer;
  color: #606266;
}
.week-label { display: inline-flex; align-items: center; gap: 4px; font-weight: 600; }
.arrow { transition: transform 0.2s; }
.arrow.folded { transform: rotate(0deg); }
.arrow:not(.folded) { transform: rotate(90deg); }
.week-sum { color: #909399; font-size: 12px; }
.days { display: flex; flex-wrap: wrap; gap: 8px; padding: 8px 0; }
.day-item { display: flex; flex-direction: column; align-items: center; gap: 4px; }
.day-cell {
  width: 52px;
  height: 34px;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 12px;
}
.day-cell.idle { background: #dcdfe6; color: #909399; }
.day-cell.normal { background: #67c23a; }
.day-cell.high { background: #e6a23c; }
.day-cell.full { background: #f56c6c; }
.day-date { font-size: 12px; color: #909399; }
.legend { display: flex; gap: 16px; margin-top: 4px; color: #909399; font-size: 12px; }
.legend-item { display: inline-flex; align-items: center; gap: 4px; }
.dot { display: inline-block; width: 10px; height: 10px; border-radius: 2px; }
.dot.idle { background: #dcdfe6; }
.dot.normal { background: #67c23a; }
.dot.high { background: #e6a23c; }
.dot.full { background: #f56c6c; }
</style>
