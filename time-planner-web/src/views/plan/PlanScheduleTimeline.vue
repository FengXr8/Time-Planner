<template>
  <div class="plan-schedule" v-loading="loading">
    <template v-if="hasData">
      <p class="section-title">计划安排</p>

      <div v-if="schedule.days.length" class="timeline">
        <div v-for="day in schedule.days" :key="day.date" class="day-group">
          <div class="day-head">
            <span>{{ fmtDay(day.date) }} · {{ day.totalMinutes }} 分钟</span>
            <el-link type="primary" :underline="false" @click="goDay(day.date)">去这天</el-link>
          </div>
          <div v-for="t in day.tasks" :key="t.planTaskId"
               class="task" :class="{ done: t.status === 'DONE' }">
            <span class="dot">{{ t.status === 'DONE' ? '✓' : '' }}</span>
            <span class="title">{{ t.title }}</span>
            <span class="meta">{{ t.subject ? t.subject + ' · ' : '' }}{{ t.estMinutes }} 分钟 · P{{ t.priority }}</span>
          </div>
        </div>
      </div>

      <div v-if="schedule.delayed.length" class="extra-group delayed">
        <p class="extra-title">延期未排入（{{ schedule.delayed.length }}）</p>
        <div v-for="t in schedule.delayed" :key="t.planTaskId" class="task">
          <span class="title">{{ t.title }}</span>
          <span class="meta">{{ t.estMinutes }} 分钟</span>
        </div>
        <p class="extra-tip">建议调整截止日期或每周投入后重新排期。</p>
      </div>

      <div v-if="schedule.pending.length" class="extra-group">
        <p class="extra-title">待排（{{ schedule.pending.length }}）</p>
        <div v-for="t in schedule.pending" :key="t.planTaskId" class="task">
          <span class="title">{{ t.title }}</span>
          <span class="meta">{{ t.estMinutes }} 分钟</span>
        </div>
      </div>
    </template>
    <el-empty v-else-if="!loading" :description="emptyText" :image-size="60" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { getPlanSchedule } from '../../api/plan'

const props = defineProps({
  plan: { type: Object, required: true }
})

const router = useRouter()
const schedule = ref(null)
const loading = ref(false)

const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const fmtDay = d => {
  const [m, day] = d.slice(5).split('-')
  return `${m}-${day} ${WEEK[new Date(`${d}T00:00:00`).getDay()]}`
}

const hasData = computed(() => !!schedule.value
  && (schedule.value.days.length > 0
    || schedule.value.delayed.length > 0
    || schedule.value.pending.length > 0))

const emptyText = computed(() => {
  const status = schedule.value?.planStatus || props.plan.status
  return ['DRAFT', 'GENERATING', 'FAILED'].includes(status) ? '计划尚未下发' : '暂无排期任务'
})

const goDay = d => router.push({ name: 'daily-task', query: { date: d } })

const load = async () => {
  loading.value = true
  try {
    schedule.value = await getPlanSchedule(props.plan.id)
  } catch {
    schedule.value = null
  } finally {
    loading.value = false
  }
}

// 父级重新排期后会把 progressPlan 换成最新行，引用变化即刷新明细
watch(() => props.plan, load)
onMounted(load)
</script>

<style scoped>
.plan-schedule { margin-top: 20px; padding-top: 16px; border-top: 1px solid #ebeef5; }
.section-title { margin: 0 0 10px; font-size: 14px; font-weight: 600; color: #303133; }
.timeline { max-height: 46vh; overflow: auto; }
.day-group { position: relative; padding-left: 14px; }
.day-group::before {
  content: '';
  position: absolute;
  left: 3px;
  top: 22px;
  bottom: 6px;
  width: 1px;
  background: #e4e7ed;
}
.day-head {
  position: sticky;
  top: 0;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 0;
  background: #fff;
  font-size: 13px;
  font-weight: 600;
  color: #606266;
}
.task {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 0;
  font-size: 13px;
  color: #303133;
}
.task .title { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task .meta { flex: none; font-size: 12px; color: #909399; }
.dot {
  flex: none;
  width: 14px;
  height: 14px;
  border: 1px solid #c0c4cc;
  border-radius: 50%;
  font-size: 10px;
  line-height: 12px;
  text-align: center;
  color: #67c23a;
}
.task.done .title { color: #909399; text-decoration: line-through; }
.task.done .dot { border-color: #67c23a; }
.extra-group { margin-top: 14px; padding: 10px 12px; border-radius: 6px; background: #f5f7fa; }
.extra-group.delayed { background: #fdf6ec; border: 1px dashed #e6a23c; }
.extra-title { margin: 0 0 6px; font-size: 13px; font-weight: 600; color: #606266; }
.extra-group.delayed .extra-title { color: #e6a23c; }
.extra-tip { margin: 6px 0 0; font-size: 12px; color: #e6a23c; }
</style>
