<template>
  <div>
    <h3 class="page-title">统计分析</h3>
    <p class="page-sub">投入口径：只统计时间块的实际投入，不主张度量学习效率或掌握度</p>

    <!-- 区间选择 + 导出 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <div class="toolbar">
        <el-date-picker
          v-model="dateRange"
          type="daterange"
          value-format="YYYY-MM-DD"
          range-separator="至"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          :clearable="false"
          style="width: 320px"
          @change="reloadAll"
        />
        <el-button :loading="exporting" type="primary" plain @click="doExport">
          导出 CSV
        </el-button>
      </div>
    </el-card>

    <!-- 总览卡片 -->
    <el-row :gutter="16" style="margin-bottom: 16px">
      <el-col :span="6" v-for="card in overviewCards" :key="card.label">
        <el-card shadow="never">
          <div class="ov-label">{{ card.label }}</div>
          <div class="ov-value">{{ card.value }}</div>
          <div class="ov-sub">{{ card.sub }}</div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 分类饼图 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <template #header>分类投入占比</template>
      <div ref="pieRef" class="chart" style="height: 340px"></div>
    </el-card>

    <!-- 每日投入折线 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <template #header>每日投入趋势（分钟）</template>
      <div ref="lineRef" class="chart" style="height: 320px"></div>
    </el-card>

    <!-- 完成率柱状 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <template #header>打卡完成率（%）</template>
      <div ref="barRef" class="chart" style="height: 320px"></div>
    </el-card>

    <!-- 计划 vs 实际 -->
    <el-card shadow="never">
      <template #header>计划 vs 实际投入</template>
      <el-table :data="planActual" style="width: 100%" empty-text="暂无已确认计划">
        <el-table-column prop="planTitle" label="计划" min-width="200" />
        <el-table-column label="计划投入" width="140" align="right">
          <template #default="{ row }">{{ fmtMinutes(row.plannedMinutes) }}</template>
        </el-table-column>
        <el-table-column label="实际投入" width="140" align="right">
          <template #default="{ row }">{{ fmtMinutes(row.actualMinutes) }}</template>
        </el-table-column>
        <el-table-column label="完成度" min-width="160">
          <template #default="{ row }">
            <el-progress
              :percentage="progressPercent(row)"
              :stroke-width="12"
              :color="row.actualMinutes >= row.plannedMinutes ? '#10b981' : '#3b82f6'"
            />
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import {
  getStatsOverview,
  getStatsCategory,
  getStatsDaily,
  getStatsCompletion,
  getStatsPlanActual,
  exportStatsCsv
} from '../api/stats'

// ---------- 区间：默认近 30 天 ----------
const today = new Date()
const startDefault = new Date(today)
startDefault.setDate(today.getDate() - 29)
const fmt = d => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const dateRange = ref([fmt(startDefault), fmt(today)])

// ---------- 数据 ----------
const overview = ref(null)
const category = ref([])
const daily = ref([])
const completion = ref([])
const planActual = ref([])
const exporting = ref(false)

const overviewCards = computed(() => {
  const o = overview.value || {}
  return [
    { label: '总投入', value: fmtMinutes(o.totalMinutes), sub: `${o.rangeDays || 0} 天区间` },
    { label: '记录天数', value: o.recordDays ?? 0, sub: '有时间块的天数' },
    { label: '日均投入', value: fmtMinutes(o.avgMinutesPerDay), sub: '总投入 / 区间天数' },
    { label: '最长连续', value: `${o.maxStreak ?? 0} 天`, sub: '区间内打卡达标连续天数' }
  ]
})

const progressPercent = row => {
  if (!row.plannedMinutes) return row.actualMinutes ? 100 : 0
  return Math.min(100, Math.round((row.actualMinutes / row.plannedMinutes) * 100))
}

const fmtMinutes = m => {
  if (m == null) return '0 分钟'
  const h = Math.floor(m / 60)
  const min = m % 60
  if (h && min) return `${h} 小时 ${min} 分`
  if (h) return `${h} 小时`
  return `${min} 分钟`
}

// ---------- 加载 ----------
const reloadAll = async () => {
  const [s, e] = dateRange.value || []
  const [ov, cat, day, comp, pa] = await Promise.all([
    getStatsOverview(s, e),
    getStatsCategory(s, e),
    getStatsDaily(s, e),
    getStatsCompletion(s, e),
    getStatsPlanActual()
  ])
  overview.value = ov
  category.value = cat || []
  daily.value = day || []
  completion.value = comp || []
  planActual.value = pa || []
  await nextTick()
  renderCharts()
}

const doExport = async () => {
  exporting.value = true
  try {
    const [s, e] = dateRange.value || []
    const blob = await exportStatsCsv(s, e)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `stats_${fmt(new Date())}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } finally {
    exporting.value = false
  }
}

// ---------- ECharts ----------
const pieRef = ref(null)
const lineRef = ref(null)
const barRef = ref(null)
let pieChart, lineChart, barChart

const renderCharts = () => {
  renderPie()
  renderLine()
  renderBar()
}

const renderPie = () => {
  if (!pieChart) return
  const data = (category.value || []).map(c => ({
    name: c.categoryName || '未分类',
    value: c.minutes || 0,
    itemStyle: { color: c.categoryColor || '#BFBFBF' }
  }))
  pieChart.setOption({
    tooltip: { trigger: 'item', formatter: '{b}: {c} 分钟 ({d}%)' },
    legend: { type: 'scroll', bottom: 0 },
    series: [{
      type: 'pie',
      radius: ['40%', '70%'],
      center: ['50%', '45%'],
      avoidLabelOverlap: true,
      label: { formatter: '{b}\n{d}%' },
      data
    }]
  }, true)
}

const renderLine = () => {
  if (!lineChart) return
  const dates = (daily.value || []).map(d => d.date)
  const minutes = (daily.value || []).map(d => d.minutes || 0)
  lineChart.setOption({
    tooltip: { trigger: 'axis', formatter: '{b}<br/>投入: {c} 分钟' },
    grid: { left: 50, right: 24, top: 24, bottom: 40 },
    xAxis: { type: 'category', data: dates, boundaryGap: false },
    yAxis: { type: 'value', name: '分钟' },
    series: [{
      type: 'line',
      smooth: true,
      data: minutes,
      areaStyle: { opacity: 0.15 },
      lineStyle: { color: '#3b82f6' },
      itemStyle: { color: '#3b82f6' }
    }]
  }, true)
}

const renderBar = () => {
  if (!barChart) return
  const dates = (completion.value || []).map(c => c.date)
  const rates = (completion.value || []).map(c => Number(c.completionRate) || 0)
  barChart.setOption({
    tooltip: { trigger: 'axis', formatter: '{b}<br/>完成率: {c}%' },
    grid: { left: 50, right: 24, top: 24, bottom: 40 },
    xAxis: { type: 'category', data: dates },
    yAxis: { type: 'value', name: '%', max: 100 },
    series: [{
      type: 'bar',
      data: rates,
      itemStyle: {
        color: params => (params.value >= 80 ? '#10b981' : '#f59e0b')
      }
    }]
  }, true)
}

const resizeAll = () => {
  pieChart?.resize()
  lineChart?.resize()
  barChart?.resize()
}

onMounted(async () => {
  pieChart = echarts.init(pieRef.value)
  lineChart = echarts.init(lineRef.value)
  barChart = echarts.init(barRef.value)
  window.addEventListener('resize', resizeAll)
  await reloadAll()
})

onUnmounted(() => {
  window.removeEventListener('resize', resizeAll)
  pieChart?.dispose()
  lineChart?.dispose()
  barChart?.dispose()
})
</script>

<style scoped>
.page-sub {
  color: #909399;
  font-size: 13px;
  margin: -4px 0 16px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 16px;
}
.ov-label {
  color: #909399;
  font-size: 13px;
}
.ov-value {
  font-size: 26px;
  font-weight: 600;
  margin: 6px 0;
  color: #303133;
}
.ov-sub {
  color: #c0c4cc;
  font-size: 12px;
}
</style>
