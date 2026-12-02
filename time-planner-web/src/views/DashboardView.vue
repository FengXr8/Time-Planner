<template>
  <div class="home">
    <!-- 后端不可达时的统一提示（替代拦截器的多条红色弹窗） -->
    <div v-if="offline" class="sg-card offline">
      <span>无法连接后端服务，当前数据为空。请在 time-planner 目录执行 .\run.ps1 启动后端。</span>
      <button class="sg-btn ghost" @click="load">重试</button>
    </div>

    <!-- 1. 问候横幅 -->
    <section class="hero">
      <div class="hero-text">
        <h1>{{ greeting }}，{{ store.nickname || '同学' }}</h1>
        <p>珍惜每一段时光，成就更好的自己。</p>
      </div>
      <span class="hero-date">{{ todayText }}</span>
    </section>

    <!-- 2. 四个数据卡片 -->
    <section class="stats">
      <div v-for="c in statCards" :key="c.label" class="sg-card stat">
        <div class="stat-head">
          <span>{{ c.label }}</span>
          <span class="stat-icon" :style="{ background: c.bg, color: c.color }">
            <SgIcon :name="c.icon" :size="20" :stroke-width="1.7" />
          </span>
        </div>
        <div class="stat-value">
          <template v-if="c.value === null">—</template>
          <template v-else>{{ c.value }}<small>{{ c.unit }}</small></template>
        </div>
        <div class="stat-sub">{{ c.sub }}</div>
      </div>
    </section>

    <!-- 3. 三栏：时间分布 / 今日清单 / 周进度+月历 -->
    <section class="row3">
      <div class="sg-card panel">
        <h3 class="sg-card-title">24小时时间分布</h3>

        <div v-if="legendItems.length" class="donut-wrap">
          <svg viewBox="0 0 160 160" class="donut">
            <circle cx="80" cy="80" r="54" fill="none" stroke="rgba(91,70,54,0.08)" stroke-width="24" />
            <circle
              v-for="seg in donutSegments"
              :key="seg.name"
              cx="80"
              cy="80"
              r="54"
              fill="none"
              :stroke="seg.color"
              stroke-width="24"
              :stroke-dasharray="`${seg.len} ${CIRC - seg.len}`"
              :stroke-dashoffset="-seg.offset"
            />
          </svg>
          <div class="donut-center">
            <b>{{ fmtClock(summary.totalMinutes) }}</b>
            <span>已记录</span>
          </div>
        </div>
        <div v-else-if="summary" class="sg-empty">
          <SgIcon name="clock" :size="36" :stroke-width="1.4" />
          <span>今天还没有时间记录</span>
          <a class="link" @click="router.push('/time-block')">去记录</a>
        </div>

        <ul v-if="legendItems.length" class="legend">
          <li v-for="c in legendItems" :key="c.name">
            <i :style="{ background: c.color }" />
            <span class="name">{{ c.name }}</span>
            <b>{{ fmtClock(c.minutes) }}</b>
          </li>
        </ul>
      </div>

      <div class="sg-card panel">
        <h3 class="sg-card-title">
          今日任务清单
          <span v-if="tasks.length" class="count">{{ pendingCount }} 项待办</span>
          <a v-if="tasks.length" class="more" @click="router.push('/daily-task')">全部</a>
        </h3>

        <ul v-if="sortedTasks.length" class="tasks">
          <li v-for="t in sortedTasks.slice(0, 6)" :key="t.id" :class="t.status.toLowerCase()">
            <button
              class="cb"
              :class="{ on: t.status === 'DONE' }"
              :disabled="t.status === 'SKIPPED' || toggling.has(t.id)"
              :aria-label="t.status === 'DONE' ? '标记为未完成' : '标记为完成'"
              @click="toggle(t)"
            >
              <svg v-if="t.status === 'DONE'" viewBox="0 0 16 16">
                <path d="m3.5 8.5 3 3 6-7" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
              <svg v-else-if="t.status === 'SKIPPED'" viewBox="0 0 16 16">
                <path d="M4 8h8" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              </svg>
            </button>
            <span class="title">{{ t.title }}</span>
            <span v-if="t.planTitle" class="src">{{ t.planTitle }}</span>
            <span class="est">{{ t.estMinutes }} 分钟</span>
          </li>
          <li v-if="sortedTasks.length > 6" class="more-row">
            还有 {{ sortedTasks.length - 6 }} 项，<a class="link" @click="router.push('/daily-task')">查看全部</a>
          </li>
        </ul>
        <div v-else-if="tasksLoaded" class="sg-empty">
          <SgIcon name="list" :size="36" :stroke-width="1.4" />
          <span>今天还没有任务</span>
          <a class="link" @click="router.push('/daily-task')">去添加</a>
        </div>
        <div v-else class="sg-empty"><span>加载中…</span></div>
      </div>

      <div class="sg-card panel">
        <h3 class="sg-card-title">本周计划进度</h3>
        <div class="week-bars">
          <div v-for="(d, i) in weekDays" :key="d.iso" class="col">
            <span class="rate">{{ d.rate === null ? '' : d.rate + '%' }}</span>
            <div class="track" :class="{ future: d.future }">
              <i :style="{ height: (d.rate || 0) + '%', background: WEEK_COLORS[i] }" />
            </div>
            <span class="label" :class="{ today: d.isToday }">{{ d.label }}</span>
          </div>
        </div>

        <h3 class="sg-card-title cal-title">
          迷你月历
          <span class="ym">{{ monthLabel }}</span>
        </h3>
        <div class="mini-cal">
          <span v-for="w in WEEKDAYS" :key="w" class="wd">{{ w }}</span>
          <button
            v-for="cell in calendarCells"
            :key="cell.key"
            class="cell"
            :class="{ blank: !cell.day, today: cell.isToday, has: cell.has, full: cell.full }"
            :disabled="!cell.has"
            :title="cell.has ? '查看当日清单' : ''"
            @click="router.push({ path: '/daily-task', query: { date: cell.date } })"
          >
            <span>{{ cell.day }}</span>
          </button>
        </div>
        <div class="cal-legend">
          <span><i class="dot full" />全部完成</span>
          <span><i class="dot part" />有未完成</span>
        </div>

        <!-- 角落小猫插画 -->
        <svg class="corner-cat" viewBox="0 0 90 50" aria-hidden="true">
          <path d="M26 36c-6-10 4-20 14-18 4-6 14-6 18 0 10-1 18 6 16 14-1 6-8 8-16 8H32z" fill="#fff7ef" stroke="#c98b5e" stroke-width="1.5" stroke-linejoin="round" />
          <path d="M40 18l-2-7 7 3M56 18l3-7 4 6" fill="#fbe3d6" stroke="#c98b5e" stroke-width="1.5" stroke-linejoin="round" />
          <path d="M70 36c6-2 10 2 10 6s-4 5-8 3" fill="none" stroke="#c98b5e" stroke-width="1.5" stroke-linecap="round" />
          <path d="M44 26c.8-1 2-1 2.8 0M53 26c.8-1 2-1 2.8 0" fill="none" stroke="#5b4636" stroke-width="1.4" stroke-linecap="round" />
          <path d="M48.5 30h3l-1.5 1.5z" fill="#f3a7a3" />
          <path d="M64 14l1.2-3 1.2 3h-2.4zM70 9l1.6-4 1.6 4H70z" fill="#a9cfe8" stroke="#7fb3d6" stroke-width=".8" />
        </svg>
      </div>
    </section>

    <!-- 4. 本周学习计划 -->
    <section class="sg-card plans">
      <div class="plans-head">
        <h3 class="sg-card-title">进行中的学习计划</h3>
        <a v-if="activeTotal" class="more" @click="router.push('/study-plan')">
          查看全部<SgIcon name="chevron-right" :size="14" />
        </a>
      </div>
      <div v-if="activePlans.length" class="plan-cards">
        <div
          v-for="(p, i) in activePlans"
          :key="p.id"
          class="plan-card"
          :style="{ '--pc': PLAN_COLORS[i % PLAN_COLORS.length] }"
          @click="router.push('/study-plan')"
        >
          <span class="mark" :class="{ done: p.rate !== null && p.rate >= 100 }">
            <SgIcon v-if="p.rate !== null && p.rate >= 100" name="check" :size="14" :stroke-width="2.2" />
          </span>
          <span class="name">{{ p.title }}</span>
          <span class="status">{{ statusText(p.status) }}</span>
          <div class="bar"><i :style="{ width: (p.rate || 0) + '%' }" /></div>
          <span class="rate">{{ p.rate === null ? '加载中…' : p.rate + '%' }}</span>
        </div>
        <span v-if="activeTotal > activePlans.length" class="plan-more">
          还有 {{ activeTotal - activePlans.length }} 个计划
        </span>
      </div>
      <div v-else-if="plansLoaded" class="sg-empty">
        <SgIcon name="notebook" :size="36" :stroke-width="1.4" />
        <span>暂无进行中的学习计划</span>
        <a class="link" @click="router.push('/study-plan')">去创建</a>
      </div>
      <div v-else class="sg-empty"><span>加载中…</span></div>
    </section>

    <!-- 5. 右下角新建悬浮按钮 -->
    <div ref="fabRef" class="fab-wrap">
      <transition name="pop">
        <div v-if="fabOpen" class="fab-menu">
          <button @click="create('task')">
            <span class="fi coral"><SgIcon name="list" :size="16" /></span>新建任务
          </button>
          <button @click="create('plan')">
            <span class="fi mint"><SgIcon name="notebook" :size="16" /></span>新建学习计划
          </button>
        </div>
      </transition>
      <button class="fab" :class="{ open: fabOpen }" aria-label="新建" @click="fabOpen = !fabOpen">
        <SgIcon name="plus" :size="22" :stroke-width="2.2" />
        <span>新建</span>
      </button>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getSummary } from '../api/timeBlock'
import { listDailyTasks, changeDailyTaskStatus, getDailyStats, getDailyCalendar } from '../api/dailyTask'
import { getStatsCompletion } from '../api/stats'
import { listPlans, getPlanProgress } from '../api/plan'
import { useUserStore } from '../stores/user'
import SgIcon from '../components/sg/SgIcon.vue'

const router = useRouter()
const store = useUserStore()

// ---------- 常量 ----------
const CIRC = 2 * Math.PI * 54
const GAP = 3
const PALETTE = ['#f3a7a3', '#a9cfe8', '#b9dfc8', '#f6c98c', '#cdbfe6', '#f8cdbc']
const WEEK_COLORS = ['#f3a7a3', '#a9cfe8', '#b9dfc8', '#f6c98c', '#cdbfe6', '#f8cdbc', '#b9dfc8']
const WEEK_LABELS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
const WEEKDAYS = ['一', '二', '三', '四', '五', '六', '日']
const PLAN_COLORS = ['#f3a7a3', '#a9cfe8', '#b9dfc8']
const ACTIVE_STATUS = ['CONFIRMED', 'PAUSED']
const STATUS_ORDER = { TODO: 0, SKIPPED: 1, DONE: 2 }
// 首页并发 6 个请求，统一静默错误，离线时只显示一条页面级提示
const SILENT = { silentError: true }

const pad = n => String(n).padStart(2, '0')
const isoDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`

const now = new Date()
const todayIso = isoDate(now)
const weekStart = new Date(now)
weekStart.setDate(now.getDate() - ((now.getDay() + 6) % 7))
const weekEnd = new Date(weekStart)
weekEnd.setDate(weekStart.getDate() + 6)

// 问候按时段变化
const hour = now.getHours()
const greeting = hour < 6 ? '凌晨好' : hour < 12 ? '上午好' : hour < 14 ? '中午好' : hour < 18 ? '下午好' : '晚上好'
const todayText = now.toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' })
const monthLabel = `${now.getFullYear()} 年 ${now.getMonth() + 1} 月`

// ---------- 状态 ----------
const summary = ref(null)        // TimeBlockSummaryVO
const tasks = ref([])            // DailyTaskVO[]
const dailyStats = ref(null)     // DailyStatsVO
const weekCompletion = ref([])   // StatsCompletionVO[]
const calDays = ref({})          // { 'yyyy-MM-dd': { has, full } }
const plans = ref([])            // 进行中计划 + 进度
const activeTotal = ref(0)
const offline = ref(false)
const loaded = reactive({ summary: false, tasks: false, plans: false })
const toggling = reactive(new Set())

const tasksLoaded = computed(() => loaded.tasks)
const plansLoaded = computed(() => loaded.plans)

// ---------- 派生：数据卡片 ----------
const fmtClock = m => (!m ? '0h' : m >= 60 ? `${(m / 60).toFixed(1)}h` : `${m}m`)
const pendingCount = computed(() => tasks.value.filter(t => t.status === 'TODO').length)

const statCards = computed(() => {
  const minutes = summary.value?.totalMinutes ?? null
  const study = minutes === null ? null : minutes >= 60 ? (minutes / 60).toFixed(1) : minutes
  const todayDone = !!dailyStats.value?.todayStats?.success
  return [
    {
      label: '今日学习时长',
      icon: 'clock',
      value: study,
      unit: minutes === null ? '' : minutes >= 60 ? 'h' : 'min',
      sub: summary.value ? `${summary.value.blockCount} 条记录` : '暂无记录',
      bg: 'rgba(169,207,232,0.3)',
      color: '#5f93b8'
    },
    {
      label: '待办任务',
      icon: 'list',
      value: loaded.tasks && tasks.value.length ? pendingCount.value : loaded.tasks ? 0 : null,
      unit: '项',
      sub: loaded.tasks ? `今日共 ${tasks.value.length} 项` : '加载中…',
      bg: 'rgba(246,201,140,0.32)',
      color: '#d9953a'
    },
    {
      label: '本周计划',
      icon: 'target',
      value: weekRate.value,
      unit: '%',
      sub: '本周清单完成率',
      bg: 'rgba(185,223,200,0.38)',
      color: '#5f9f7d'
    },
    {
      label: '连续打卡',
      icon: 'flame',
      value: dailyStats.value ? dailyStats.value.currentStreak : null,
      unit: '天',
      sub: dailyStats.value ? (todayDone ? '今日已打卡' : '今日还未打卡') : '加载中…',
      bg: 'rgba(243,167,163,0.32)',
      color: '#d9736f'
    }
  ]
})

// ---------- 派生：环形图 ----------
const legendItems = computed(() => {
  const list = summary.value?.byCategory || []
  return [...list]
    .sort((a, b) => b.minutes - a.minutes)
    .map((c, i) => ({
      ...c,
      color: /^#[0-9a-fA-F]{6}$/.test(c.categoryColor || '') ? c.categoryColor : PALETTE[i % PALETTE.length]
    }))
})

const donutSegments = computed(() => {
  const total = legendItems.value.reduce((s, c) => s + c.minutes, 0)
  if (!total) return []
  let acc = 0
  return legendItems.value.map(c => {
    const raw = (c.minutes / total) * CIRC
    const seg = { name: c.name, color: c.color, len: Math.max(raw - GAP, 1), offset: acc + GAP / 2 }
    acc += raw
    return seg
  })
})

// ---------- 派生：今日清单 ----------
const sortedTasks = computed(() =>
  [...tasks.value].sort(
    (a, b) =>
      (STATUS_ORDER[a.status] ?? 9) - (STATUS_ORDER[b.status] ?? 9) ||
      (a.sortOrder ?? 0) - (b.sortOrder ?? 0) ||
      a.id - b.id
  )
)

// ---------- 派生：本周进度 ----------
const completionByDate = computed(() => {
  const map = {}
  for (const c of weekCompletion.value || []) map[c.date] = c
  return map
})

const weekDays = computed(() =>
  WEEK_LABELS.map((label, i) => {
    const d = new Date(weekStart)
    d.setDate(weekStart.getDate() + i)
    const iso = isoDate(d)
    const c = completionByDate.value[iso]
    return {
      iso,
      label,
      isToday: iso === todayIso,
      future: d > now,
      rate: c && c.total > 0 ? Math.round((c.done / c.total) * 100) : null
    }
  })
)

// 本周计划 %：截至今天，有任务的日子的总完成率
const weekRate = computed(() => {
  let done = 0
  let total = 0
  for (const d of weekDays.value) {
    if (d.future) continue
    const c = completionByDate.value[d.iso]
    if (c && c.total > 0) {
      done += c.done
      total += c.total
    }
  }
  return total ? Math.round((done / total) * 100) : null
})

// ---------- 派生：迷你月历 ----------
const calendarCells = computed(() => {
  const y = now.getFullYear()
  const m = now.getMonth()
  const offset = (new Date(y, m, 1).getDay() + 6) % 7
  const days = new Date(y, m + 1, 0).getDate()
  const cells = []
  for (let i = 0; i < offset; i++) cells.push({ key: `b${i}`, day: null })
  for (let d = 1; d <= days; d++) {
    const date = `${y}-${pad(m + 1)}-${pad(d)}`
    const info = calDays.value[date]
    cells.push({ key: date, day: d, date, isToday: date === todayIso, has: !!info, full: !!info?.full })
  }
  while (cells.length % 7) cells.push({ key: `e${cells.length}`, day: null })
  return cells
})

// ---------- 派生：学习计划 ----------
const activePlans = computed(() => plans.value.slice(0, 3))
const statusText = s => ({ CONFIRMED: '进行中', PAUSED: '已暂停' }[s] || s)

// ---------- 行为 ----------
// 无响应（连接拒绝/超时）才算离线；业务错误（有 response）不算
const isNetworkError = e => !e?.response

async function load() {
  offline.value = false
  const [s, t, d, w, c, p] = await Promise.allSettled([
    getSummary(todayIso, SILENT),
    listDailyTasks(todayIso, SILENT),
    getDailyStats(todayIso, SILENT),
    getStatsCompletion(isoDate(weekStart), isoDate(weekEnd), SILENT),
    getDailyCalendar(todayIso.slice(0, 7), SILENT),
    listPlans(SILENT)
  ])
  const data = r => (r.status === 'fulfilled' ? r.value : null)

  summary.value = data(s)
  loaded.summary = s.status === 'fulfilled'
  tasks.value = data(t) || []
  loaded.tasks = t.status === 'fulfilled'
  dailyStats.value = data(d)
  weekCompletion.value = data(w) || []

  const cal = data(c)
  const map = {}
  for (const day of cal?.days || []) {
    map[day.date] = { has: true, full: day.tasks.length > 0 && day.tasks.every(x => x.status === 'DONE') }
  }
  calDays.value = map

  const active = (data(p) || []).filter(x => ACTIVE_STATUS.includes(x.status))
  loaded.plans = p.status === 'fulfilled'
  activeTotal.value = active.length
  plans.value = active.slice(0, 3).map(x => ({ ...x, rate: null }))

  offline.value = [s, t, d, w, c, p].some(r => r.status === 'rejected' && isNetworkError(r.reason))

  // 进度逐个拉取，单个失败不影响其他计划
  await Promise.all(
    plans.value.map(async (plan, idx) => {
      try {
        const pr = await getPlanProgress(plan.id, SILENT)
        plans.value[idx].rate = typeof pr?.completionRate === 'number' ? pr.completionRate : null
      } catch {
        plans.value[idx].rate = null
      }
    })
  )
}

// 勾选：乐观更新，失败回滚；SKIPPED 不可切换
async function toggle(t) {
  if (toggling.has(t.id)) return
  const next = t.status === 'DONE' ? 'TODO' : 'DONE'
  const prev = t.status
  toggling.add(t.id)
  t.status = next
  try {
    await changeDailyTaskStatus(t.id, next)
    // 连续打卡依赖今日统计，成功后静默刷新
    getDailyStats(todayIso, SILENT).then(s => (dailyStats.value = s)).catch(() => {})
  } catch {
    t.status = prev
    ElMessage.error('更新失败，请稍后再试')
  } finally {
    toggling.delete(t.id)
  }
}

// ---------- 悬浮按钮 ----------
const fabOpen = ref(false)
const fabRef = ref(null)

function create(kind) {
  fabOpen.value = false
  router.push(kind === 'task' ? '/daily-task' : '/study-plan')
}

function onDocClick(e) {
  if (fabOpen.value && fabRef.value && !fabRef.value.contains(e.target)) fabOpen.value = false
}

onMounted(() => {
  document.addEventListener('click', onDocClick)
  load()
})

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocClick)
})
</script>

<style scoped>
.home {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 20px;
  max-width: 1400px;
  margin: 0 auto;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}

.link,
.more {
  color: var(--sg-coral-deep);
  font-weight: 700;
  cursor: pointer;
}

.link:hover,
.more:hover {
  text-decoration: underline;
}

.offline {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 18px;
  font-size: 13px;
  color: var(--sg-brown-2);
}

.offline .sg-btn {
  flex: 0 0 auto;
  height: 34px;
  padding: 0 14px;
}

/* ---------- 1. 问候横幅 ---------- */
.hero {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 150px;
  padding: 28px 36px;
  overflow: hidden;
  border-radius: var(--sg-radius);
  background-image: url('../assets/banner-greet.webp');
  background-size: cover;
  background-position: center;
  background-repeat: no-repeat;
  box-shadow: 0 6px 22px rgba(120, 90, 60, 0.1);
}

.hero::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: var(--sg-radius);
  box-shadow: inset 0 0 0 1.5px rgba(255, 255, 255, 0.55);
  pointer-events: none;
}

.hero h1 {
  margin: 0 0 8px;
  font-family: var(--sg-font-round);
  font-size: 30px;
  font-weight: 700;
  color: var(--sg-brown);
  text-shadow: 0 1px 0 rgba(255, 255, 255, 0.7);
}

.hero p {
  margin: 0;
  font-size: 14px;
  color: var(--sg-brown-2);
}

.hero-date {
  position: relative;
  padding: 6px 14px;
  font-size: 13px;
  color: var(--sg-brown-2);
  background: rgba(255, 251, 244, 0.72);
  border-radius: var(--sg-radius);
  backdrop-filter: blur(4px);
}

/* ---------- 2. 数据卡片 ---------- */
.stats {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 18px;
}

.stat {
  padding: 16px 20px 14px;
}

.stat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 14px;
  color: var(--sg-brown-2);
}

.stat-icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 12px;
}

.stat-value {
  margin-top: 8px;
  font-family: var(--sg-font-round);
  font-size: 30px;
  font-weight: 700;
  line-height: 1.1;
  color: var(--sg-brown);
}

.stat-value small {
  margin-left: 4px;
  font-size: 15px;
  font-weight: 600;
  color: var(--sg-brown-3);
}

.stat-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--sg-brown-3);
}

/* ---------- 3. 三栏 ---------- */
.row3 {
  display: grid;
  grid-template-columns: 1fr 1.15fr 1fr;
  gap: 18px;
}

.panel {
  padding: 18px 20px 16px;
}

.panel .sg-card-title {
  margin-bottom: 12px;
}

.sg-card-title .count {
  margin-left: auto;
  font-family: var(--sg-font);
  font-size: 12px;
  font-weight: 500;
  color: var(--sg-brown-3);
}

.sg-card-title .more {
  margin-left: auto;
  font-family: var(--sg-font);
  font-size: 13px;
  font-weight: 600;
}

.sg-card-title .count + .more {
  margin-left: 10px;
}

/* 环形图 */
.donut-wrap {
  position: relative;
  width: 170px;
  margin: 0 auto 12px;
}

.donut {
  display: block;
  width: 170px;
  height: 170px;
  transform: rotate(-90deg);
}

.donut-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  pointer-events: none;
}

.donut-center b {
  font-family: var(--sg-font-round);
  font-size: 24px;
  color: var(--sg-brown);
}

.donut-center span {
  font-size: 12px;
  color: var(--sg-brown-3);
}

.legend {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.legend li {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 12.5px;
  color: var(--sg-brown-2);
}

.legend li i {
  flex: 0 0 auto;
  width: 10px;
  height: 10px;
  border-radius: 50% 10px 50% 10px;
  transform: rotate(-20deg);
}

.legend li .name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.legend li b {
  color: var(--sg-brown);
  font-weight: 600;
}

/* 今日任务清单 */
.tasks {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.tasks li {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 38px;
  padding: 4px 8px;
  border-radius: 12px;
  transition: background 0.15s ease;
}

.tasks li:hover {
  background: rgba(255, 255, 255, 0.55);
}

.tasks li.more-row {
  justify-content: center;
  min-height: 30px;
  font-size: 12.5px;
  color: var(--sg-brown-3);
}

.cb {
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 1.8px solid var(--sg-brown-3);
  border-radius: 7px 6px 8px 6px;
  background: rgba(255, 255, 255, 0.6);
  color: #fff;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease, transform 0.1s ease;
}

.cb:hover:not(:disabled) {
  border-color: var(--sg-mint-deep);
}

.cb:active:not(:disabled) {
  transform: scale(0.92);
}

.cb.on {
  background: var(--sg-mint-deep);
  border-color: var(--sg-mint-deep);
}

.cb:disabled {
  cursor: default;
}

.tasks .title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tasks .src {
  flex: 0 1 auto;
  max-width: 40%;
  overflow: hidden;
  padding: 2px 8px;
  font-size: 11px;
  color: var(--sg-brown-3);
  text-overflow: ellipsis;
  white-space: nowrap;
  background: rgba(169, 207, 232, 0.22);
  border-radius: 10px;
}

.tasks .est {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--sg-brown-3);
}

.tasks li.done .title {
  color: var(--sg-brown-3);
  text-decoration: line-through;
}

.tasks li.skipped .title {
  color: var(--sg-brown-3);
  opacity: 0.7;
}

/* 周进度条 */
.week-bars {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 8px;
  margin: 4px 0 16px;
}

.week-bars .col {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.week-bars .rate {
  height: 14px;
  font-size: 10.5px;
  color: var(--sg-brown-3);
}

.week-bars .track {
  position: relative;
  width: 18px;
  height: 78px;
  overflow: hidden;
  background: rgba(91, 70, 54, 0.07);
  border-radius: 10px;
}

.week-bars .track.future {
  background: rgba(91, 70, 54, 0.04);
  border: 1.2px dashed rgba(91, 70, 54, 0.14);
}

.week-bars .track i {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  border-radius: 10px;
  transition: height 0.4s ease;
}

.week-bars .label {
  font-size: 11px;
  color: var(--sg-brown-3);
}

.week-bars .label.today {
  font-weight: 700;
  color: var(--sg-coral-deep);
}

/* 迷你月历 */
.cal-title {
  margin-top: 4px !important;
}

.sg-card-title .ym {
  margin-left: auto;
  font-family: var(--sg-font);
  font-size: 12px;
  font-weight: 500;
  color: var(--sg-brown-3);
}

.mini-cal {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 2px;
}

.mini-cal .wd {
  text-align: center;
  font-size: 11px;
  color: var(--sg-brown-3);
}

.mini-cal .cell {
  position: relative;
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  margin: 0 auto;
  padding: 0;
  border: none;
  border-radius: 9px;
  font-family: var(--sg-font);
  font-size: 12px;
  color: var(--sg-brown-2);
  background: transparent;
  cursor: default;
}

.mini-cal .cell.blank {
  visibility: hidden;
}

.mini-cal .cell.has {
  cursor: pointer;
}

.mini-cal .cell.has::after {
  content: '';
  position: absolute;
  bottom: 3px;
  left: 50%;
  width: 5px;
  height: 5px;
  margin-left: -2.5px;
  background: var(--sg-tangerine-deep);
  border-radius: 50%;
}

.mini-cal .cell.full::after {
  background: var(--sg-mint-deep);
}

.mini-cal .cell.has:hover {
  background: rgba(169, 207, 232, 0.3);
}

.mini-cal .cell.today {
  background: var(--sg-tangerine);
  color: var(--sg-brown);
  font-weight: 700;
}

.cal-legend {
  display: flex;
  gap: 14px;
  margin-top: 10px;
  font-size: 11.5px;
  color: var(--sg-brown-3);
}

.cal-legend span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.cal-legend .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.cal-legend .dot.full {
  background: var(--sg-mint-deep);
}

.cal-legend .dot.part {
  background: var(--sg-tangerine-deep);
}

.corner-cat {
  position: absolute;
  right: 14px;
  bottom: 40px;
  width: 70px;
  height: 40px;
  pointer-events: none;
}

/* ---------- 4. 学习计划 ---------- */
.plans-head {
  display: flex;
  align-items: center;
}

.plans-head .sg-card-title {
  margin-bottom: 0;
}

.plans-head .more {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.plan-cards {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
  margin-top: 14px;
}

.plan-card {
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: 6px 10px;
  padding: 14px 16px;
  background: rgba(255, 255, 255, 0.5);
  border-radius: 16px;
  cursor: pointer;
  transition: transform 0.15s ease, box-shadow 0.15s ease;
}

.plan-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 6px 16px rgba(120, 90, 60, 0.1);
}

.plan-card .mark {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border: 1.8px solid var(--pc);
  border-radius: 7px 6px 8px 6px;
  color: #fff;
}

.plan-card .mark.done {
  background: var(--pc);
}

.plan-card .name {
  overflow: hidden;
  font-size: 15px;
  font-weight: 700;
  color: var(--sg-brown);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.plan-card .status {
  padding: 2px 8px;
  font-size: 11px;
  color: var(--sg-brown-2);
  background: color-mix(in srgb, var(--pc) 30%, white);
  border-radius: 10px;
}

.plan-card .bar {
  grid-column: 1 / -1;
  height: 8px;
  overflow: hidden;
  background: rgba(91, 70, 54, 0.07);
  border-radius: 6px;
}

.plan-card .bar i {
  display: block;
  height: 100%;
  background: linear-gradient(90deg, color-mix(in srgb, var(--pc) 70%, white), var(--pc));
  border-radius: 6px;
  transition: width 0.4s ease;
}

.plan-card .rate {
  grid-column: 1 / -1;
  font-size: 12px;
  color: var(--sg-brown-3);
}

.plan-more {
  align-self: center;
  font-size: 12.5px;
  color: var(--sg-brown-3);
}

/* ---------- 5. 悬浮按钮 ---------- */
.fab-wrap {
  position: fixed;
  right: 32px;
  bottom: 32px;
  z-index: 30;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.fab-menu {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 8px;
  background: var(--sg-card-solid);
  border-radius: var(--sg-radius);
  box-shadow: 0 10px 28px rgba(120, 90, 60, 0.18);
}

.fab-menu button {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 40px;
  padding: 0 14px 0 6px;
  border: none;
  border-radius: 12px;
  font-family: var(--sg-font);
  font-size: 14px;
  color: var(--sg-brown);
  background: transparent;
  cursor: pointer;
  white-space: nowrap;
}

.fab-menu button:hover {
  background: rgba(243, 167, 163, 0.18);
}

.fab-menu .fi {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 10px;
}

.fab-menu .fi.coral {
  color: var(--sg-coral-deep);
  background: rgba(243, 167, 163, 0.28);
}

.fab-menu .fi.mint {
  color: #5f9f7d;
  background: rgba(185, 223, 200, 0.4);
}

.fab {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0;
  width: 66px;
  height: 66px;
  padding: 0;
  border: 3px solid rgba(255, 255, 255, 0.85);
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(145deg, #f7b4b0, var(--sg-coral-deep));
  box-shadow: 0 8px 22px rgba(232, 141, 136, 0.45);
  cursor: pointer;
  transition: transform 0.15s ease, box-shadow 0.15s ease;
}

.fab span {
  font-family: var(--sg-font-round);
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
}

.fab:hover {
  transform: translateY(-2px) scale(1.03);
  box-shadow: 0 12px 26px rgba(232, 141, 136, 0.5);
}

.fab.open svg {
  transform: rotate(45deg);
}

.fab svg {
  transition: transform 0.2s ease;
}

.pop-enter-active,
.pop-leave-active {
  transition: opacity 0.15s ease, transform 0.15s ease;
}

.pop-enter-from,
.pop-leave-to {
  opacity: 0;
  transform: translateY(8px) scale(0.96);
}

/* ---------- 响应式 ---------- */
@media (max-width: 1200px) {
  .row3 {
    grid-template-columns: 1fr 1fr;
  }

  .row3 .panel:last-child {
    grid-column: 1 / -1;
  }
}

@media (max-width: 900px) {
  .stats {
    grid-template-columns: 1fr 1fr;
  }

  .row3 {
    grid-template-columns: 1fr;
  }

  .plan-cards {
    grid-template-columns: 1fr;
  }

  .hero h1 {
    font-size: 24px;
  }
}
</style>
