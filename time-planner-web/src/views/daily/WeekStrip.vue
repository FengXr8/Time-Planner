<template>
  <div class="week-strip">
    <div class="strip">
      <button
        v-for="d in history"
        :key="d.date"
        type="button"
        class="day"
        :class="{ active: d.date === current }"
        @click="$emit('select', d.date)"
      >
        <span class="wd">{{ weekdayOf(d.date) }}</span>
        <span class="md">{{ shortDate(d.date) }}</span>
        <span class="cnt" :class="stateOf(d)">{{ d.total ? `${d.done}/${d.total}` : '—' }}</span>
        <span class="bar" :class="stateOf(d)" />
      </button>
    </div>
    <el-button class="month-btn" @click="$emit('open-month')">
      <el-icon style="margin-right: 4px"><Calendar /></el-icon>
      月视图
    </el-button>
  </div>
</template>

<script setup>
defineProps({
  /** 近 7 天统计（DailyStatsVO.history） */
  history: { type: Array, default: () => [] },
  /** 当前选中日期 yyyy-MM-dd */
  current: { type: String, default: '' }
})

defineEmits(['select', 'open-month'])

const WEEK = ['日', '一', '二', '三', '四', '五', '六']

const weekdayOf = d => WEEK[new Date(`${d}T00:00:00`).getDay()]
const shortDate = d => String(d || '').substring(5)
const stateOf = d => (!d || !d.total ? 'none' : d.success ? 'ok' : 'bad')
</script>

<style scoped>
.week-strip {
  display: flex;
  align-items: stretch;
  gap: 12px;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 12px;
  margin-bottom: 16px;
}
.strip {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 8px;
}
.day {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: 8px 4px 6px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: #fafafa;
  cursor: pointer;
  transition: all 0.15s;
  font: inherit;
}
.day:hover {
  border-color: #c6e2ff;
  background: #f5f9ff;
}
.day.active {
  border-color: #409eff;
  background: #ecf5ff;
}
.wd {
  font-size: 12px;
  color: #909399;
}
.md {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
}
.cnt {
  font-size: 12px;
  color: #909399;
}
.cnt.ok {
  color: #67c23a;
}
.cnt.bad {
  color: #e6a23c;
}
.bar {
  width: 26px;
  height: 4px;
  border-radius: 2px;
  margin-top: 3px;
  background: #e4e7ed;
}
.bar.ok {
  background: #67c23a;
}
.bar.bad {
  background: #e6a23c;
}
.bar.none {
  background: #e4e7ed;
}
.month-btn {
  flex-shrink: 0;
}
</style>
