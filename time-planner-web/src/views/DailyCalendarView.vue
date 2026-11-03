<template>
  <div class="calendar-page">
    <!-- 顶栏：返回 / 切月 / 视图切换 -->
    <div class="top-bar">
      <el-button circle @click="back">
        <el-icon><ArrowLeft /></el-icon>
      </el-button>
      <div class="month-nav">
        <el-button circle :disabled="loading" @click="changeMonth(-1)">
          <el-icon><ArrowLeft /></el-icon>
        </el-button>
        <span class="month-label">{{ monthLabel }}</span>
        <el-button circle :disabled="loading" @click="changeMonth(1)">
          <el-icon><ArrowRight /></el-icon>
        </el-button>
      </div>
      <div class="spacer" />
      <el-radio-group v-model="view" size="default">
        <el-radio-button value="grid">
          <el-icon style="vertical-align: -2px"><Grid /></el-icon> 月历
        </el-radio-button>
        <el-radio-button value="rows">
          <el-icon style="vertical-align: -2px"><List /></el-icon> 按计划
        </el-radio-button>
      </el-radio-group>
    </div>

    <div v-loading="loading">
      <CalendarGridView
        v-if="view === 'grid'"
        :days="days"
        :month="month"
        :today="today"
        @pick="pickDate"
      />
      <CalendarRowsView
        v-else
        :days="days"
        :month="month"
        :today="today"
        @pick="pickDate"
      />
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getDailyCalendar } from '../api/dailyTask'
import CalendarGridView from './daily/CalendarGridView.vue'
import CalendarRowsView from './daily/CalendarRowsView.vue'
import { todayStr, pad } from './daily/calendarUtils'

const router = useRouter()

const today = todayStr()
const month = ref(today.substring(0, 7))
const view = ref('grid')
const days = ref([])
const loading = ref(false)

/** 月数据内存缓存：同月往返不重复请求 */
const cache = {}

const monthLabel = computed(() => {
  const y = month.value.slice(0, 4)
  const m = +month.value.slice(5, 7)
  return `${y} 年 ${m} 月`
})

async function load() {
  if (cache[month.value]) {
    days.value = cache[month.value]
    return
  }
  loading.value = true
  try {
    const data = await getDailyCalendar(month.value)
    cache[month.value] = data?.days || []
    days.value = cache[month.value]
  } finally {
    loading.value = false
  }
}

function changeMonth(delta) {
  const y = +month.value.slice(0, 4)
  const m = +month.value.slice(5, 7)
  const d = new Date(y, m - 1 + delta, 1)
  month.value = `${d.getFullYear()}-${pad(d.getMonth() + 1)}`
  load()
}

function pickDate(date) {
  router.push({ path: '/daily-task', query: { date } })
}

function back() {
  router.push('/daily-task')
}

onMounted(load)
</script>

<style scoped>
.calendar-page {
  max-width: 1080px;
}
.top-bar {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 16px;
}
.month-nav {
  display: flex;
  align-items: center;
  gap: 12px;
}
.month-label {
  font-size: 17px;
  font-weight: 700;
  color: #303133;
  min-width: 110px;
  text-align: center;
}
.spacer {
  flex: 1;
}
</style>
