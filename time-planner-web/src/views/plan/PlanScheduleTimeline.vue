<template>
  <div class="plan-schedule" v-loading="loading">
    <template v-if="hasAny">
      <div class="sec-head">
        <p class="section-title">计划安排</p>
        <div class="tools">
          <el-select v-model="statusFilter" size="small" style="width: 104px">
            <el-option label="全部状态" value="ALL" />
            <el-option label="未完成" value="UNDONE" />
            <el-option label="已完成" value="DONE" />
            <el-option label="延期" value="DELAYED" />
            <el-option label="待排" value="PENDING" />
          </el-select>
          <el-link v-if="visibleDays.length" type="primary" :underline="false" @click="toggleAll">
            {{ allCollapsed ? '全部展开' : '全部收起' }}
          </el-link>
        </div>
      </div>

      <div v-if="visibleDays.length" class="timeline">
        <div v-for="day in visibleDays" :key="day.date" class="day-group">
          <div class="day-head" @click="toggleDay(day.date)">
            <span class="chev">{{ isCollapsed(day.date) ? '▸' : '▾' }}</span>
            <span class="day-date">{{ fmtDay(day.date) }}</span>
            <span class="day-total">
              {{ day.totalMinutes }} 分钟 · {{ day.tasks.length }} 个任务<template v-if="isCollapsed(day.date)"> · 已完成 {{ doneCount(day) }}</template>
            </span>
            <el-link type="primary" :underline="false" @click.stop="goDay(day.date)">去这天</el-link>
          </div>
          <template v-if="!isCollapsed(day.date)">
            <div v-for="t in day.tasks" :key="t.planTaskId" class="task" :class="{ done: t.status === 'DONE' }">
              <span class="dot">{{ t.status === 'DONE' ? '✓' : '' }}</span>
              <div class="task-body">
                <div class="task-title">{{ t.title }}</div>
                <div class="task-meta">{{ t.subject ? t.subject + ' · ' : '' }}{{ t.estMinutes }} 分钟 · P{{ t.priority }}</div>
                <div v-if="t.completionCriteria" class="task-criteria">完成标准：{{ t.completionCriteria }}</div>
              </div>
            </div>
          </template>
        </div>
      </div>

      <div v-if="showDelayed" class="extra-group delayed">
        <p class="extra-title">延期未排入（{{ schedule.delayed.length }}）</p>
        <div v-for="t in schedule.delayed" :key="t.planTaskId" class="task">
          <div class="task-body">
            <div class="task-title">{{ t.title }}</div>
            <div class="task-meta">{{ t.estMinutes }} 分钟</div>
          </div>
        </div>
        <p class="extra-tip">建议调整截止日期或每周投入后重新排期。</p>
      </div>

      <div v-if="showPending" class="extra-group">
        <p class="extra-title">待排任务（{{ schedule.pending.length }}）</p>
        <div v-for="t in schedule.pending" :key="t.planTaskId" class="task">
          <div class="task-body">
            <div class="task-title">{{ t.title }}</div>
            <div class="task-meta">{{ t.estMinutes }} 分钟</div>
          </div>
        </div>
        <p class="extra-tip pending-tip">确认下发后自动纳入排期。</p>
      </div>

      <el-empty v-if="!visibleDays.length && !showDelayed && !showPending" description="没有符合筛选条件的任务" :image-size="60" />
    </template>
    <el-empty v-else-if="!loading" :description="emptyText" :image-size="60" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { getPlanSchedule } from '../../api/plan'

const props = defineProps({ plan: { type: Object, required: true } })
const router = useRouter()
const schedule = ref(null)
const loading = ref(false)
const statusFilter = ref('ALL')
const collapsedDates = ref(new Set())

const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const fmtDay = date => {
  const d = new Date(`${date}T00:00:00`)
  return `${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${WEEK[d.getDay()]}`
}

const hasAny = computed(() => !!schedule.value
  && (schedule.value.days.length > 0 || schedule.value.delayed.length > 0 || schedule.value.pending.length > 0))

// 状态筛选：未完成 = 每日清单中的待办 + 延期 + 待排；延期/待排只显示对应分组
const matchDayTask = t => {
  if (statusFilter.value === 'DONE') return t.status === 'DONE'
  if (statusFilter.value === 'UNDONE') return t.status !== 'DONE'
  return true
}
const visibleDays = computed(() => {
  if (!schedule.value) return []
  if (['DELAYED', 'PENDING'].includes(statusFilter.value)) return []
  return schedule.value.days
    .map(d => ({ ...d, tasks: d.tasks.filter(matchDayTask) }))
    .filter(d => d.tasks.length > 0)
})
const showDelayed = computed(() => !!schedule.value && schedule.value.delayed.length > 0
  && ['ALL', 'UNDONE', 'DELAYED'].includes(statusFilter.value))
const showPending = computed(() => !!schedule.value && schedule.value.pending.length > 0
  && ['ALL', 'UNDONE', 'PENDING'].includes(statusFilter.value))

// 按天折叠，默认全部展开；组头始终保留日期/分钟/任务数
const isCollapsed = date => collapsedDates.value.has(date)
const toggleDay = date => {
  const next = new Set(collapsedDates.value)
  if (next.has(date)) next.delete(date)
  else next.add(date)
  collapsedDates.value = next
}
const allCollapsed = computed(() => visibleDays.value.length > 0
  && visibleDays.value.every(d => collapsedDates.value.has(d.date)))
const toggleAll = () => {
  collapsedDates.value = allCollapsed.value ? new Set() : new Set(visibleDays.value.map(d => d.date))
}
const doneCount = day => day.tasks.filter(t => t.status === 'DONE').length

const emptyText = computed(() => {
  if (['GENERATING', 'FAILED'].includes(props.plan.status)) return '计划尚未生成'
  if (props.plan.status === 'DRAFT') return '计划尚未下发，确认后生成每日排期'
  return '暂无排期任务'
})
const goDay = date => router.push({ path: '/daily-task', query: { date } })

const load = async () => {
  if (!props.plan?.id) return
  loading.value = true
  try {
    schedule.value = await getPlanSchedule(props.plan.id)
  } catch {
    schedule.value = null
  } finally {
    loading.value = false
  }
}
// 进度卡重排/暂停等操作会更新 plan，随之刷新排期
watch(() => props.plan, load)
onMounted(load)
</script>

<style scoped>
.plan-schedule {
  color: var(--sg-brown);
  font-family: var(--sg-font);
}
.sec-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.section-title { margin: 0; font-size: 14px; font-weight: 700; color: var(--sg-brown); font-family: var(--sg-font-round); }
.tools { display: flex; align-items: center; gap: 12px; }
.timeline { margin-top: 12px; }
.day-group {
  border: 1px solid rgba(91, 70, 54, 0.08);
  border-radius: var(--sg-radius);
  padding: 12px 14px;
  margin-top: 10px;
  background: rgba(255, 251, 244, 0.6);
  transition: background 0.15s ease;
}
.day-group:hover { background: rgba(255, 248, 236, 0.9); }
.day-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  cursor: pointer;
  padding: 4px 0;
}
.chev { color: var(--sg-brown-3); font-size: 12px; }
.day-date { font-size: 13px; font-weight: 700; color: var(--sg-brown); font-family: var(--sg-font-round); }
.day-total { flex: 1; font-size: 12px; color: var(--sg-brown-2); }
.task { display: flex; gap: 8px; margin-top: 10px; }
.dot {
  flex: none;
  width: 16px;
  height: 16px;
  margin-top: 2px;
  border: 1.6px solid rgba(91, 70, 54, 0.25);
  border-radius: 50%;
  font-size: 11px;
  line-height: 13px;
  text-align: center;
  color: #fff;
  background: #fff;
}
.task.done .dot { background: var(--sg-mint-deep); border-color: var(--sg-mint-deep); }
.task-body { flex: 1; min-width: 0; }
.task-title { font-size: 13px; line-height: 1.5; color: var(--sg-brown); overflow-wrap: anywhere; }
.task.done .task-title { color: var(--sg-brown-3); text-decoration: line-through; }
.task-meta { margin-top: 3px; font-size: 12px; color: var(--sg-brown-2); }
.task-criteria { margin-top: 3px; font-size: 12px; line-height: 1.5; color: var(--sg-brown-3); }
.extra-group {
  margin-top: 12px;
  padding: 12px 14px;
  border-radius: var(--sg-radius);
  background: rgba(169, 207, 232, 0.18);
}
.extra-group.delayed {
  background: rgba(246, 201, 140, 0.2);
  border: 1px dashed var(--sg-tangerine);
}
.extra-title { margin: 0; font-size: 13px; font-weight: 700; color: var(--sg-brown-2); font-family: var(--sg-font-round); }
.extra-group.delayed .extra-title { color: #b9761f; }
.extra-tip { margin: 8px 0 0; font-size: 12px; color: #b9761f; }
.pending-tip { color: var(--sg-brown-3); }

:deep(.el-link--primary) { color: var(--sg-coral-deep) !important; }
:deep(.el-link--primary:hover) { color: var(--sg-coral) !important; }
:deep(.el-select .el-input__wrapper) { border-radius: 10px; box-shadow: 0 0 0 1px rgba(91, 70, 54, 0.12) inset; }
:deep(.el-empty__description p) { color: var(--sg-brown-3); }
</style>
