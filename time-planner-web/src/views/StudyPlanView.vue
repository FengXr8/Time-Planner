<template>
  <div class="sg-plan-page" v-loading="loading">
    <!-- ============ 列表模式（拾光风） ============ -->
    <template v-if="mode === 'list'">
      <header class="sg-page-head">
        <span class="sg-head-icon"><SgIcon name="book" :size="30" /></span>
        <div class="sg-head-text">
          <h1>学习计划</h1>
          <p>把目标拆成每天都能完成的小步。</p>
        </div>
      </header>

      <div v-if="offline" class="sg-offline-tip">
        <SgIcon name="bell" :size="16" /> 后端似乎离线了，部分数据暂时加载不到，稍后再来看看吧～
      </div>

      <!-- 四张统计卡 -->
      <section class="sg-stat-row">
        <div v-for="c in statCards" :key="c.label" class="sg-card sg-stat-card" :style="{ background: c.bg }">
          <div class="sg-stat-icon" :style="{ background: c.color }">
            <SgIcon :name="c.icon" :size="20" />
          </div>
          <div class="sg-stat-body">
            <div class="sg-stat-value">
              <span class="num">{{ c.value }}</span><span class="unit">{{ c.unit }}</span>
            </div>
            <div class="sg-stat-label">{{ c.label }}</div>
            <div class="sg-stat-sub">{{ c.sub }}</div>
          </div>
        </div>
      </section>

      <!-- 主区：左列卡片 + 右栏 -->
      <div class="sg-plan-grid">
        <section class="sg-plan-left">
          <!-- 筛选胶囊行 -->
          <div class="sg-filter-bar">
            <div class="sg-capsules">
              <button
                v-for="f in STATUS_FILTERS"
                :key="f.value"
                class="sg-capsule"
                :class="{ active: filterStatus === f.value }"
                @click="filterStatus = f.value"
              >{{ f.label }}</button>
            </div>
            <div class="sg-filter-actions">
              <el-select v-model="sortBy" class="sg-sort-select">
                <el-option label="最新创建" value="created_desc" />
                <el-option label="最早创建" value="created_asc" />
                <el-option label="截止日期 近→远" value="deadline_asc" />
                <el-option label="截止日期 远→近" value="deadline_desc" />
              </el-select>
              <button class="sg-btn sg-new-btn" @click="openCreateChooser">
                <SgIcon name="plus" :size="15" /> 新建学习计划
              </button>
            </div>
          </div>

          <!-- 计划卡片列表 -->
          <div v-if="displayPlans.length" class="sg-plan-cards">
            <article
              v-for="(p, idx) in displayPlans"
              :key="p.id"
              class="sg-card sg-plan-card"
              :class="'card-' + p.status"
            >
              <div class="sg-card-art" :class="p.goalType === 'EXAM' ? 'art-exam' : 'art-skill'">
                <img :src="artFor(p)" alt="" @error="onArtError" />
              </div>
              <div class="sg-card-main">
                <div class="sg-card-top">
                  <h3 class="sg-card-name" :style="{ color: titleColor(idx) }">{{ p.title }}</h3>
                  <el-dropdown trigger="click" popper-class="sg-dropdown" @command="cmd => onCardCommand(cmd, p)">
                    <button class="sg-more-btn" type="button"><SgIcon name="more" :size="18" /></button>
                    <template #dropdown>
                      <el-dropdown-menu>
                        <template v-for="(it, i) in menuItems(p)" :key="i">
                          <el-dropdown-item :command="it.cmd" :divided="it.danger">
                            <span :style="{ color: it.danger ? '#d9736f' : '' }">{{ it.label }}</span>
                          </el-dropdown-item>
                        </template>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </div>
                <div class="sg-card-meta">
                  <span class="meta-date"><SgIcon name="calendar" :size="13" /> {{ dateRange(p) }}</span>
                  <span class="sg-tag" :class="'tag-' + p.status">{{ statusText(p.status) }}</span>
                </div>

                <div v-if="showProgress(p)" class="sg-card-progress">
                  <div class="prog-head">
                    <span>进度</span>
                    <span class="prog-pct">{{ progressOf(p)?.completionRate ?? 0 }}%</span>
                  </div>
                  <div class="prog-track">
                    <div class="prog-bar" :class="{ mint: p.status === 'COMPLETED' }"
                         :style="{ width: (progressOf(p)?.completionRate ?? 0) + '%' }"></div>
                  </div>
                  <div class="prog-next">
                    <SgIcon name="check" :size="13" /> 下一项任务：{{ progressOf(p)?.nextTaskTitle || '—' }}
                  </div>
                </div>
                <div v-else class="sg-card-progress placeholder">
                  <span class="prog-next">{{ progressPlaceholder(p) }}</span>
                </div>

                <button
                  class="sg-btn ghost sg-detail-btn"
                  @click="enterDetail(p)"
                ><SgIcon name="doc" :size="15" /> 查看详情</button>
              </div>
            </article>
          </div>

          <!-- 筛选无匹配 -->
          <div v-else-if="plans.length" class="sg-filter-empty">
            <SgIcon name="search" :size="18" /> 没有符合筛选条件的计划，换个状态看看吧
          </div>

          <!-- 空态引导卡 -->
          <div v-else class="sg-card sg-empty-card">
            <div class="empty-art">
              <SgIcon name="book" :size="36" />
            </div>
            <h3>还没有学习计划</h3>
            <p>和 AI 聊一聊，把目标拆成每天都能完成的小步。</p>
            <div class="empty-actions">
              <button class="sg-btn" @click="router.push('/plan-chat')">
                <SgIcon name="spark" :size="15" /> 和 AI 制定第一份计划
              </button>
              <button class="sg-btn ghost" @click="openCreateChooser">表单创建</button>
            </div>
          </div>
        </section>

        <aside class="sg-plan-right">
          <!-- 本周学习负荷 -->
          <div class="sg-card sg-side-card">
            <h3 class="sg-card-title"><SgIcon name="chart" :size="16" /> 本周学习负荷</h3>
            <div class="sg-load-list">
              <div v-for="d in weekLoadDays" :key="d.iso" class="sg-load-row">
                <span class="load-label">{{ d.label }}</span>
                <div class="load-track">
                  <div class="load-bar" :style="{ width: d.pct + '%', background: barColor(d.minutes) }"></div>
                </div>
                <span class="load-val">{{ d.valText }}</span>
              </div>
            </div>
          </div>

          <!-- 计划排期甘特 -->
          <div class="sg-card sg-side-card">
            <div class="sg-gantt-head">
              <button class="gantt-nav" type="button" @click="shiftWeek(-1)">
                <SgIcon name="chevron-left" :size="16" />
              </button>
              <span class="gantt-range">{{ ganttRangeText }}</span>
              <button class="gantt-nav" type="button" @click="shiftWeek(1)">
                <SgIcon name="chevron-right" :size="16" />
              </button>
            </div>
            <div class="sg-gantt-weekdays">
              <span v-for="d in ganttWeekDays" :key="d.iso" :class="{ today: d.iso === todayIso }">
                {{ d.day }}
              </span>
            </div>
            <div v-if="ganttPlans.length" class="sg-gantt-rows">
              <div v-for="(gp, gi) in ganttPlans" :key="gp.id" class="sg-gantt-row">
                <div class="gantt-rowhead">
                  <span class="gantt-dot" :style="{ background: planColor(gi) }"></span>
                  <span class="gantt-name">{{ gp.title }}</span>
                </div>
                <div class="gantt-cells">
                  <div v-for="d in ganttWeekDays" :key="d.iso" class="gantt-cell"
                       :class="{ today: d.iso === todayIso }">
                    <span v-if="gp.cells[d.iso]" class="task-capsule">{{ gp.cells[d.iso] > 9 ? '9+' : gp.cells[d.iso] }}</span>
                  </div>
                </div>
                <div v-if="gp.noSchedule" class="gantt-nosched">未下发</div>
              </div>
            </div>
            <div v-else class="sg-empty">
              <SgIcon name="calendar" :size="28" /> 暂无活跃计划的排期
            </div>
          </div>
        </aside>
      </div>

      <!-- 最近调度结果横幅 -->
      <div v-if="recentDispatch" class="sg-card sg-banner">
        <div class="banner-left">
          <span class="banner-title">
            <SgIcon name="calendar-check" :size="17" />
            已确认新的学习排期<span v-if="recentDispatch.taskCount != null">（共 {{ recentDispatch.taskCount }} 项任务）</span>
          </span>
          <span class="banner-time">排期确认时间：{{ fmtTime(recentDispatch.createdAt) }}</span>
        </div>
        <button class="sg-btn" @click="viewRecentDispatch">
          查看排期 <SgIcon name="arrow-right" :size="15" />
        </button>
      </div>

      <!-- 新建方式二选一：手动清单 / AI 制定 -->
      <div v-if="createChooser" class="sg-chooser-mask" @click.self="createChooser = false">
        <div class="sg-chooser">
          <h3 class="sg-chooser-title">怎么开始这份计划？</h3>
          <p class="sg-chooser-sub">两种方式之后都能改，先选个顺手的。</p>
          <div class="sg-chooser-cards">
            <button class="sg-card sg-chooser-card" type="button" @click="startManual">
              <span class="chooser-icon manual"><SgIcon name="list" :size="22" /></span>
              <b>手动自己计划</b>
              <span class="chooser-desc">自己定阶段和任务，确认后做到哪项就打卡哪项，不预先排期。</span>
            </button>
            <button class="sg-card sg-chooser-card" type="button" @click="startAi">
              <span class="chooser-icon ai"><SgIcon name="spark" :size="22" /></span>
              <b>AI 帮我制定</b>
              <span class="chooser-desc">说说目标和每周能投入的时间，AI 帮你拆成可编辑的阶段任务。</span>
            </button>
          </div>
          <button class="sg-chooser-cancel" type="button" @click="createChooser = false">先不用了</button>
        </div>
      </div>
    </template>

    <!-- ============ 整页详情（拾光风） ============ -->
    <PlanDetailView
      v-else-if="mode === 'detail'"
      :plan-id="detailPlanId"
      :refresh-key="detailRefreshKey"
      @back="backToList"
      @command="onDetailCommand"
      @replan="openReplan"
      @updated="onDetailUpdated"
    />

    <!-- ============ 表单创建 / 生成中 / 预览 / 下发结果（逻辑不动，仅拾光外壳） ============ -->
    <div v-else class="sg-mode-shell">
      <button class="sg-back-link" type="button" @click="backToList">
        <SgIcon name="chevron-left" :size="14" /> 返回学习计划
      </button>
      <div class="sg-mode-body">
        <ManualPlanEditor
          v-if="mode === 'manual'"
          :plan-id="manualPlanId"
          @saved="onManualSaved"
          @confirmed="onManualConfirmed"
          @cancel="backToList"
        />
        <GoalFormStep v-else-if="mode === 'create'" @submit="onCreate" @cancel="mode = 'list'" />
        <GeneratingPanel v-else-if="mode === 'generating'" :plan-id="activePlanId"
                         @done="onGenerated" @retry="mode = 'create'" @back="backToList" />
        <PlanPreviewStep v-else-if="mode === 'preview' && activePlan" :plan="activePlan" :auto-confirm="autoConfirm"
                         @saved="backToList" @back="backToList" @dispatched="onDispatched" />
        <DispatchResult v-else-if="mode === 'dispatch' && activePlan && dispatchResult"
                        :plan="activePlan" :result="dispatchResult" @back="backToList" />
      </div>
    </div>

    <!-- 滚动重排抽屉：预览 / 版本历史（保持原样） -->
    <ReplanDrawer v-model="replanDrawer" :plan="replanPlan" @updated="onReplanUpdated" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  completePlan, confirmManualPlan, copyPlan, createPlan, deletePlan, getPlan,
  getPlanProgress, getPlanSchedule, getRecentDispatch, listPlans,
  pausePlan, resumePlan
} from '../api/plan'
import { getDailyCalendar } from '../api/dailyTask'
import SgIcon from '../components/sg/SgIcon.vue'
import GoalFormStep from './plan/GoalFormStep.vue'
import GeneratingPanel from './plan/GeneratingPanel.vue'
import PlanPreviewStep from './plan/PlanPreviewStep.vue'
import DispatchResult from './plan/DispatchResult.vue'
import PlanDetailView from './plan/PlanDetailView.vue'
import ManualPlanEditor from './plan/ManualPlanEditor.vue'
import ReplanDrawer from './plan/ReplanDrawer.vue'
import examArt from '../assets/plan-art-exam.webp'
import skillArt from '../assets/plan-art-skill.webp'

const mode = ref('list')   // list | detail | create | generating | preview | dispatch | manual
const route = useRoute()
const router = useRouter()
const plans = ref([])
const loading = ref(false)
const offline = ref(false)
const activePlanId = ref(null)
const activePlan = ref(null)
const dispatchResult = ref(null)
const autoConfirm = ref(false)
const detailPlanId = ref(null)
const detailRefreshKey = ref(0)
const replanDrawer = ref(false)
const replanPlan = ref(null)
// 新建方式二选一 + 手动清单计划（null=新建，有值=编辑已存在）
const createChooser = ref(false)
const manualPlanId = ref(null)

// 拾光风列表：进度 / 周历 / 排期 / 最近调度
const progressMap = ref({})   // planId -> PlanProgressVO
const weekCal = ref({})       // iso -> DailyTaskVO[]（本周，合并跨月）
const scheduleMap = ref({})   // planId -> PlanScheduleVO
const recentDispatch = ref(null)
const ganttOffset = ref(0)    // 0=本周，<0 前周，>0 后周

const STATUS_FILTERS = [
  { label: '全部', value: '' },
  { label: '生成中', value: 'GENERATING' },
  { label: '草稿', value: 'DRAFT' },
  { label: '已确认', value: 'CONFIRMED' },
  { label: '暂停', value: 'PAUSED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '生成失败', value: 'FAILED' }
]
const WEEK_LABELS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
const ACTIVE_STATUS = ['CONFIRMED', 'PAUSED']
const SILENT = { silentError: true }
// 标题文字色按计划顺序轮换糖果色
const TITLE_COLORS = ['#e88d88', '#7fb3d6', '#8cc9a8', '#e9ab55', '#a98fd6']
const PLAN_DOT_COLORS = ['#f3a7a3', '#a9cfe8', '#b9dfc8', '#f6c98c', '#cdbfe6']

const pad = n => String(n).padStart(2, '0')
const isoDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
const ym = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}`
const fmtDate = s => (s ? String(s).slice(0, 10) : '')
const fmtTime = s => {
  if (!s) return ''
  const d = new Date(s)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}
const isNetworkError = e => !e?.response

// 周一为一周起点
const weekStartOf = (offset = 0) => {
  const now = new Date()
  const ws = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  ws.setDate(ws.getDate() - ((ws.getDay() + 6) % 7) + offset * 7)
  return ws
}
const weekDaysOf = offset => {
  const ws = weekStartOf(offset)
  return Array.from({ length: 7 }, (_, i) => {
    const d = new Date(ws)
    d.setDate(ws.getDate() + i)
    return { iso: isoDate(d), label: WEEK_LABELS[i], day: d.getDate(), dateObj: d }
  })
}
const todayIso = isoDate(new Date())

const statusText = s => ({ GENERATING: '生成中', DRAFT: '草稿', CONFIRMED: '已确认', PAUSED: '已暂停', COMPLETED: '已完成', FAILED: '生成失败' }[s] || s)

// 列表筛选与排序（纯前端，不调后端）
const filterStatus = ref('')
const sortBy = ref('created_desc')
const displayPlans = computed(() => {
  let list = plans.value
  if (filterStatus.value) {
    list = list.filter(p => p.status === filterStatus.value)
  }
  const sorted = [...list]
  switch (sortBy.value) {
    case 'created_asc':
      sorted.sort((a, b) => new Date(a.createdAt) - new Date(b.createdAt))
      break
    case 'deadline_asc':
      sorted.sort((a, b) => new Date(a.deadline) - new Date(b.deadline))
      break
    case 'deadline_desc':
      sorted.sort((a, b) => new Date(b.deadline) - new Date(a.deadline))
      break
    case 'created_desc':
    default:
      sorted.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt))
  }
  return sorted
})

const activePlans = computed(() => plans.value.filter(p => ACTIVE_STATUS.includes(p.status)))
const titleColor = idx => TITLE_COLORS[idx % TITLE_COLORS.length]
const planColor = idx => PLAN_DOT_COLORS[idx % PLAN_DOT_COLORS.length]
const artFor = p => (p.goalType === 'EXAM' ? examArt : skillArt)
const onArtError = e => { e.target.style.display = 'none' }
const showProgress = p => ACTIVE_STATUS.includes(p.status) || p.status === 'COMPLETED'
const progressOf = p => progressMap.value[p.id]
const progressPlaceholder = p => ({
  GENERATING: '生成中，暂未排期…',
  DRAFT: '草稿，确认下发后可见进度',
  FAILED: '生成失败，暂无进度'
}[p.status] || '')
const dateRange = p => {
  const first = progressOf(p)?.firstDate
  const end = fmtDate(p.deadline)
  if (first && end) return `${fmtDate(first)} ~ ${end}`
  return end || '—'
}

// 「…」更多菜单项：按现有操作列显隐条件
const isManualPlan = p => p.createMode === 'MANUAL'
const menuItems = p => {
  const items = []
  const s = p.status
  // 手动清单计划：不预先下发，确认/编辑都走 manual 专用链路（避免误触 AI 的下发/重排/复制）
  if (isManualPlan(p)) {
    if (s === 'DRAFT') {
      items.push({ label: '编辑阶段任务', cmd: 'manual-edit' })
      items.push({ label: '确认计划', cmd: 'manual-confirm' })
      items.push({ label: '删除', cmd: 'delete', danger: true })
    }
    if (s === 'CONFIRMED') {
      items.push({ label: '编辑阶段任务', cmd: 'manual-edit' })
      items.push({ label: '完成', cmd: 'complete' })
    }
    if (s === 'PAUSED') items.push({ label: '完成', cmd: 'complete' })
    return items
  }
  if (s === 'DRAFT') {
    items.push({ label: '预览 / 编辑', cmd: 'preview' })
    items.push({ label: '确认下发', cmd: 'confirm' })
    items.push({ label: '复制', cmd: 'copy' })
  }
  if (s === 'GENERATING') items.push({ label: '查看进度', cmd: 'generating' })
  if (s === 'CONFIRMED') {
    items.push({ label: '滚动重排', cmd: 'replan' })
    items.push({ label: '暂停', cmd: 'pause' })
    items.push({ label: '完成', cmd: 'complete' })
  }
  if (s === 'PAUSED') {
    items.push({ label: '恢复', cmd: 'resume' })
    items.push({ label: '完成', cmd: 'complete' })
  }
  if (s === 'FAILED') items.push({ label: '查看', cmd: 'generating' })
  if (['DRAFT', 'GENERATING', 'FAILED'].includes(s)) items.push({ label: '删除', cmd: 'delete', danger: true })
  return items
}
const onCardCommand = (cmd, p) => {
  switch (cmd) {
    case 'preview': return enterPreview(p.id)
    case 'confirm': return enterPreviewAndConfirm(p.id)
    case 'manual-edit': return openManualEditor(p.id)
    case 'manual-confirm': return onManualConfirm(p)
    case 'copy': return onCopy(p)
    case 'generating': return enterGenerating(p)
    case 'replan': return openReplan(p)
    case 'pause': return onPause(p)
    case 'resume': return onResume(p)
    case 'complete': return onComplete(p)
    case 'delete': return onDelete(p)
  }
}

// ---------- 统计卡 / 负荷 / 甘特 派生 ----------
const weekAgg = computed(() => {
  const days = weekDaysOf(0)
  let done = 0
  let total = 0
  let planMin = 0
  const perDay = days.map(d => {
    const tasks = weekCal.value[d.iso] || []
    const dd = tasks.filter(t => t.status === 'DONE').length
    const tt = tasks.filter(t => t.status !== 'SKIPPED').length
    const pm = tasks.filter(t => t.source === 'PLAN').reduce((s, t) => s + (t.estMinutes || 0), 0)
    done += dd
    total += tt
    planMin += pm
    return { ...d, done: dd, total: tt, minutes: pm }
  })
  return { done, total, planMin, perDay }
})

const capacityMinutes = computed(() =>
  activePlans.value.reduce(
    (s, p) => s + (Number(p.weeklyHours) || 0) * 5 * 60 + (Number(p.weekendHours) || 0) * 2 * 60,
    0
  )
)

const loadPct = computed(() => {
  const cap = capacityMinutes.value
  const used = weekAgg.value.planMin
  if (!cap || !used) return null
  return Math.min(100, Math.round((used / cap) * 100))
})

const overallRate = computed(() => {
  let num = 0
  let den = 0
  for (const p of activePlans.value) {
    const pr = progressMap.value[p.id]
    const rate = typeof pr?.completionRate === 'number' ? pr.completionRate : 0
    const total = pr?.totalTasks || 0
    num += rate * total
    den += total
  }
  return den ? Math.round(num / den) : null
})

const statCards = computed(() => {
  const agg = weekAgg.value
  const weekDone = agg.total ? `${agg.done} / ${agg.total}` : '0 / 0'
  return [
    {
      label: '进行中',
      value: plans.value.filter(p => p.status === 'CONFIRMED').length,
      unit: '个',
      sub: '已确认的学习计划',
      icon: 'list',
      bg: 'rgba(243,167,163,0.30)',
      color: '#d9736f'
    },
    {
      label: '本周完成',
      value: weekDone,
      unit: '',
      sub: '跳过不计入分母',
      icon: 'check',
      bg: 'rgba(169,207,232,0.30)',
      color: '#5f93b8'
    },
    {
      label: '本周负荷',
      value: loadPct.value ?? '—',
      unit: loadPct.value == null ? '' : '%',
      sub: capacityMinutes.value ? `容量约 ${(capacityMinutes.value / 60).toFixed(0)}h` : '暂无排期',
      icon: 'flame',
      bg: 'rgba(246,201,140,0.30)',
      color: '#d9953a'
    },
    {
      label: '总体进度',
      value: overallRate.value ?? '—',
      unit: overallRate.value == null ? '' : '%',
      sub: '活跃计划按任务加权',
      icon: 'sunflower',
      bg: 'rgba(185,223,200,0.32)',
      color: '#5f9f7d'
    }
  ]
})

const weekLoadDays = computed(() => {
  const max = Math.max(1, ...weekAgg.value.perDay.map(d => d.minutes))
  return weekAgg.value.perDay.map(d => ({
    ...d,
    pct: Math.round((d.minutes / max) * 100),
    valText: d.minutes > 0 ? `${(d.minutes / 60).toFixed(1)}h` : '—'
  }))
})

// 条色按负荷高低轮换糖果色
const barColor = minutes => {
  if (minutes <= 0) return 'rgba(91,70,54,0.08)'
  if (minutes < 60) return 'linear-gradient(90deg,#b9dfc8,#8cc9a8)'
  if (minutes < 120) return 'linear-gradient(90deg,#a9cfe8,#7fb3d6)'
  if (minutes < 180) return 'linear-gradient(90deg,#f6c98c,#e9ab55)'
  return 'linear-gradient(90deg,#f3a7a3,#e88d88)'
}

const ganttWeekDays = computed(() => weekDaysOf(ganttOffset.value))
const ganttRangeText = computed(() => {
  const ds = ganttWeekDays.value[0].dateObj
  const de = ganttWeekDays.value[6].dateObj
  if (ds.getMonth() === de.getMonth()) {
    return `${ds.getFullYear()}年${ds.getMonth() + 1}月${ds.getDate()}日 ~ ${de.getDate()}日`
  }
  return `${ds.getFullYear()}年${ds.getMonth() + 1}月${ds.getDate()}日 ~ ${de.getMonth() + 1}月${de.getDate()}日`
})
const shiftWeek = delta => { ganttOffset.value += delta }

const ganttPlans = computed(() => {
  const isos = new Set(ganttWeekDays.value.map(d => d.iso))
  return activePlans.value.map(p => {
    const sch = scheduleMap.value[p.id]
    const cells = {}
    let hasAny = false
    for (const day of sch?.days || []) {
      const iso = fmtDate(day.date)
      if (isos.has(iso)) {
        cells[iso] = (day.tasks || []).length
        hasAny = true
      }
    }
    return { id: p.id, title: p.title, cells, noSchedule: !hasAny }
  })
})

const viewRecentDispatch = () => {
  const t = recentDispatch.value?.planTitle
  const p = plans.value.find(x => x.title === t) || activePlans.value[0]
  if (p) enterDetail(p)
}

// ---------- 数据加载：全部 Promise.allSettled + silentError ----------
async function loadAll() {
  loading.value = true
  offline.value = false

  // 本周若跨月则并拉两个月
  const months = [...new Set(weekDaysOf(0).map(d => ym(d.dateObj)))]
  const [listRes, recentRes, ...calResults] = await Promise.allSettled([
    listPlans(SILENT),
    getRecentDispatch(SILENT),
    ...months.map(m => getDailyCalendar(m, SILENT))
  ])
  const ok = r => (r.status === 'fulfilled' ? r.value : null)

  plans.value = ok(listRes) || []
  recentDispatch.value = ok(recentRes) || null

  const calMap = {}
  for (const cr of calResults) {
    for (const day of ok(cr)?.days || []) {
      calMap[fmtDate(day.date)] = day.tasks || []
    }
  }
  weekCal.value = calMap

  offline.value = [listRes, recentRes, ...calResults].some(
    r => r.status === 'rejected' && isNetworkError(r.reason)
  )

  // 活跃计划并发拉进度 + 排期
  const acts = activePlans.value
  const [progRes, schedRes] = await Promise.all([
    Promise.allSettled(acts.map(p => getPlanProgress(p.id, SILENT))),
    Promise.allSettled(acts.map(p => getPlanSchedule(p.id, SILENT)))
  ])
  const pm = {}
  const sm = {}
  acts.forEach((p, i) => {
    if (progRes[i]?.status === 'fulfilled') pm[p.id] = progRes[i].value
    if (schedRes[i]?.status === 'fulfilled') sm[p.id] = schedRes[i].value
  })
  progressMap.value = pm
  scheduleMap.value = sm

  loading.value = false
}

// 兼容原有 handler：刷新列表即全量重载
const loadList = () => loadAll()

const onCreate = async form => {
  try {
    const res = await createPlan(form)
    activePlanId.value = res.id
    mode.value = 'generating'
  } catch { /* 拦截器已提示 */ }
}

const onGenerated = plan => {
  activePlan.value = plan
  autoConfirm.value = false
  mode.value = 'preview'
}

/** 预览页确认下发成功：直接进入结果页 */
const onDispatched = ({ plan, result }) => {
  activePlan.value = plan
  dispatchResult.value = result
  mode.value = 'dispatch'
}

/** 列表「确认下发」：进入预览页并自动弹下发预览，避免绕过预览直接下发 */
const enterPreviewAndConfirm = async id => {
  try {
    const res = await getPlan(id)
    // 手动清单计划的确认不预先下发，直接回编辑器里确认
    if (res.createMode === 'MANUAL') {
      openManualEditor(res.id)
      return
    }
    activePlan.value = res
    autoConfirm.value = true
    mode.value = 'preview'
  } catch { /* 拦截器已提示 */ }
}

// ---------- 手动清单计划入口 ----------
const openCreateChooser = () => { createChooser.value = true }
const startManual = () => {
  createChooser.value = false
  manualPlanId.value = null
  mode.value = 'manual'
}
const startAi = () => {
  createChooser.value = false
  mode.value = 'create'
}
const openManualEditor = id => {
  manualPlanId.value = id ?? null
  mode.value = 'manual'
}
/** 编辑器「保存草稿」：留在本页继续编辑，记住新生成的 id */
const onManualSaved = id => {
  manualPlanId.value = id
  loadList()
}
/** 编辑器确认成功：直接进详情页看任务清单 */
const onManualConfirmed = id => {
  detailPlanId.value = id
  detailRefreshKey.value++
  mode.value = 'detail'
  loadList()
}
/** 列表/详情「确认计划」：只改状态，不预先下发 */
const onManualConfirm = async row => {
  try {
    await ElMessageBox.confirm(
      `确认「${row.title}」后不会预先排期，做到哪项就在任务列表打卡哪项。`,
      '确认计划',
      { type: 'info', confirmButtonText: '确认', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await confirmManualPlan(row.id)
    ElMessage.success('已确认，可以开始打卡了')
    if (mode.value === 'detail') detailRefreshKey.value++
    loadList()
  } catch { /* 拦截器已提示 */ }
}

/** 进入整页详情（拾光风） */
const enterDetail = row => {
  detailPlanId.value = row?.id ?? null
  mode.value = 'detail'
}

/** 详情页更多菜单操作转发：复用列表页已有处理，动作后刷新详情 */
const onDetailCommand = async (cmd, row) => {
  switch (cmd) {
    case 'preview': return enterPreview(row.id)
    case 'confirm': return enterPreviewAndConfirm(row.id)
    case 'manual-edit': return openManualEditor(row.id)
    case 'manual-confirm': await onManualConfirm(row); break
    case 'copy': return onCopy(row)
    case 'generating': return enterGenerating(row)
    case 'replan': return openReplan(row)
    case 'pause': await onPause(row); break
    case 'resume': return onResume(row)   // 恢复后进入 dispatch 结果页
    case 'complete': await onComplete(row); break
    case 'delete': await onDelete(row); backToList(); return
  }
  if (mode.value === 'detail') {
    detailRefreshKey.value++
    loadList()
  }
}

/** 详情页参数调整成功后：刷新列表 + 详情数据 */
const onDetailUpdated = () => {
  detailRefreshKey.value++
  loadList()
}

/** 滚动重排抽屉 */
const openReplan = row => {
  replanPlan.value = row
  replanDrawer.value = true
}

const onReplanUpdated = async () => {
  await loadList()
  const latest = plans.value.find(p => p.id === replanPlan.value?.id)
  if (latest) replanPlan.value = latest
  if (mode.value === 'detail') detailRefreshKey.value++
}

const onPause = async row => {
  try {
    await ElMessageBox.confirm(
      `暂停「${row.title}」后将移除明天及以后的清单一览（今天与已完成的任务不受影响）。`,
      '暂停计划',
      { type: 'warning', confirmButtonText: '暂停', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await pausePlan(row.id)
    ElMessage.success('已暂停')
    loadList()
  } catch { /* 拦截器已提示 */ }
}

const onResume = async row => {
  try {
    await ElMessageBox.confirm('恢复后将为剩余任务重新排期，并把暂停时移除的清单项加回来。',
      '恢复计划', { type: 'info', confirmButtonText: '恢复', cancelButtonText: '取消' })
  } catch {
    return
  }
  try {
    const result = await resumePlan(row.id)
    const plan = await getPlan(row.id)
    activePlan.value = plan
    dispatchResult.value = result
    mode.value = 'dispatch'
    ElMessage.success('已恢复')
  } catch { /* 拦截器已提示 */ }
}

const onComplete = async row => {
  try {
    await ElMessageBox.confirm('完成后计划不再产生新的每日任务；已排入的清单保持不变。',
      '完成计划', { type: 'warning', confirmButtonText: '完成', cancelButtonText: '取消' })
  } catch {
    return
  }
  try {
    await completePlan(row.id)
    ElMessage.success('已完成')
    loadList()
  } catch { /* 拦截器已提示 */ }
}

const onDelete = async row => {
  try {
    await ElMessageBox.confirm(
      `删除后不可恢复，确定删除「${row.title}」吗？`,
      '删除计划',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await deletePlan(row.id)
    ElMessage.success('已删除')
    loadList()
  } catch { /* 拦截器已提示 */ }
}

const onCopy = async row => {
  try {
    const res = await copyPlan(row.id)
    activePlanId.value = res.id
    mode.value = 'generating'
    ElMessage.success('已复制，正在重新生成')
  } catch { /* 拦截器已提示 */ }
}

const enterGenerating = row => {
  activePlanId.value = row.id
  mode.value = 'generating'
}

const enterPreview = async id => {
  try {
    const res = await getPlan(id)
    // 手动清单计划不走 AI 预览页（那里会整树覆盖 + 要求排期参数）
    if (res.createMode === 'MANUAL') {
      openManualEditor(res.id)
      return
    }
    activePlan.value = res
    autoConfirm.value = false
    mode.value = 'preview'
  } catch { /* 拦截器已提示 */ }
}

const backToList = () => {
  activePlanId.value = null
  activePlan.value = null
  dispatchResult.value = null
  autoConfirm.value = false
  manualPlanId.value = null
  mode.value = 'list'
  loadList()
}

onMounted(() => {
  loadList()
  // 对话层降级落点：/study-plan?mode=create 直接进表单，省掉用户再点一次
  if (route.query.mode === 'create') {
    mode.value = 'create'
  }
  // 任务待办页「来自手动学习计划」的只读记录点击后直达对应计划详情
  const qid = Number(route.query.planId)
  if (Number.isFinite(qid) && qid > 0) {
    detailPlanId.value = qid
    mode.value = 'detail'
  }
})
</script>

<style scoped>
.sg-plan-page {
  position: relative;
  min-height: 100%;
  padding: 4px 2px 32px;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}

/* ---------- 标题行 ---------- */
.sg-page-head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 18px;
}
.sg-head-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 52px;
  height: 52px;
  border-radius: 18px;
  background: linear-gradient(135deg, var(--sg-coral), var(--sg-peach));
  color: #fff;
  box-shadow: 0 6px 16px rgba(232, 141, 136, 0.32);
}
.sg-head-text h1 {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 26px;
  font-weight: 700;
  color: var(--sg-brown);
  letter-spacing: 0.5px;
}
.sg-head-text p {
  margin: 2px 0 0;
  font-size: 13px;
  color: var(--sg-brown-2);
}

.sg-offline-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  padding: 10px 16px;
  border-radius: var(--sg-radius);
  background: rgba(246, 201, 140, 0.35);
  color: var(--sg-brown);
  font-size: 13px;
}

/* ---------- 统计卡 ---------- */
.sg-stat-row {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin-bottom: 18px;
}
.sg-stat-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px;
}
.sg-stat-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  border-radius: 14px;
  color: #fff;
  flex-shrink: 0;
}
.sg-stat-value {
  display: flex;
  align-items: baseline;
  gap: 3px;
  line-height: 1.1;
}
.sg-stat-value .num {
  font-family: var(--sg-font-round);
  font-size: 26px;
  font-weight: 700;
  color: var(--sg-brown);
}
.sg-stat-value .unit {
  font-size: 13px;
  color: var(--sg-brown-2);
}
.sg-stat-label {
  margin-top: 3px;
  font-size: 13px;
  color: var(--sg-brown-2);
  font-weight: 600;
}
.sg-stat-sub {
  margin-top: 2px;
  font-size: 11px;
  color: var(--sg-brown-3);
}

/* ---------- 主网格 ---------- */
.sg-plan-grid {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.sg-plan-left { flex: 1; min-width: 0; }
.sg-plan-right { width: 340px; flex-shrink: 0; display: flex; flex-direction: column; gap: 16px; }

/* ---------- 筛选胶囊行 ---------- */
.sg-filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.sg-capsules {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.sg-capsule {
  height: 32px;
  padding: 0 16px;
  border: 1.5px solid rgba(91, 70, 54, 0.18);
  border-radius: 999px;
  background: rgba(255, 251, 244, 0.7);
  color: var(--sg-brown-2);
  font-family: var(--sg-font-round);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}
.sg-capsule:hover { background: rgba(255, 251, 244, 0.95); }
.sg-capsule.active {
  background: var(--sg-coral-deep);
  border-color: var(--sg-coral-deep);
  color: #fff;
  box-shadow: 0 4px 10px rgba(232, 141, 136, 0.3);
}
.sg-filter-actions { display: flex; align-items: center; gap: 10px; }
.sg-sort-select { width: 200px; }
.sg-sort-select :deep(.el-select__wrapper) {
  min-height: 40px;
  padding: 0 14px;
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.7);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.18) inset;
  font-family: var(--sg-font-round);
  font-size: 14px;
  transition: box-shadow 0.15s ease, background 0.15s ease;
}
.sg-sort-select :deep(.el-select__wrapper:hover) {
  background: rgba(255, 251, 244, 0.95);
}
.sg-sort-select :deep(.el-select__wrapper.is-hovering:not(.is-focused)) {
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.28) inset;
}
.sg-sort-select :deep(.el-select__wrapper.is-focused) {
  box-shadow: 0 0 0 1.5px var(--sg-coral) inset;
}
.sg-sort-select :deep(.el-select__selected-item) {
  color: var(--sg-brown);
  font-weight: 600;
}
.sg-new-btn { height: 40px; padding: 0 20px; }

/* ---------- 计划卡片 ---------- */
.sg-plan-cards { display: flex; flex-direction: column; gap: 14px; }
.sg-plan-card {
  display: flex;
  overflow: hidden;
}
.sg-card-art {
  position: relative;
  width: 132px;
  flex-shrink: 0;
  background: linear-gradient(135deg, #fbeedb, #f4dfc6);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.sg-card-art.art-exam { background: linear-gradient(135deg, #fbe4d6, #f6d0b8); }
.sg-card-art.art-skill { background: linear-gradient(135deg, #e0f0e6, #c8e6d4); }
.sg-card-art img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.sg-card-main {
  flex: 1;
  min-width: 0;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.sg-card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.sg-card-name {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 18px;
  font-weight: 700;
  line-height: 1.3;
  word-break: break-word;
}
.sg-more-btn {
  border: none;
  background: transparent;
  color: var(--sg-brown-3);
  cursor: pointer;
  padding: 4px;
  border-radius: 8px;
  display: inline-flex;
}
.sg-more-btn:hover { background: rgba(91, 70, 54, 0.06); color: var(--sg-brown); }
.sg-card-meta {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 12.5px;
  color: var(--sg-brown-2);
}
.meta-date { display: inline-flex; align-items: center; gap: 4px; }
.sg-tag {
  display: inline-block;
  padding: 2px 11px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  font-family: var(--sg-font-round);
}
.tag-GENERATING { background: rgba(246, 201, 140, 0.35); color: #b9761f; }
.tag-DRAFT { background: rgba(169, 207, 232, 0.35); color: #4a7ba0; }
.tag-CONFIRMED { background: rgba(243, 167, 163, 0.35); color: #c25a56; }
.tag-PAUSED { background: rgba(205, 191, 230, 0.45); color: #7a63a8; }
.tag-COMPLETED { background: rgba(185, 223, 200, 0.45); color: #3f7d5a; }
.tag-FAILED { background: rgba(229, 155, 155, 0.32); color: #b5544f; }

.sg-card-progress { display: flex; flex-direction: column; gap: 5px; }
.sg-card-progress.placeholder { padding: 4px 0; }
.prog-head {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--sg-brown-2);
}
.prog-pct { font-family: var(--sg-font-round); font-weight: 700; color: var(--sg-brown); }
.prog-track {
  width: 100%;
  height: 8px;
  border-radius: 999px;
  background: rgba(91, 70, 54, 0.08);
  overflow: hidden;
}
.prog-bar {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--sg-coral), var(--sg-tangerine));
  transition: width 0.4s ease;
}
.prog-bar.mint { background: linear-gradient(90deg, var(--sg-mint), #7cc29a); }
.prog-next {
  font-size: 12.5px;
  color: var(--sg-brown-2);
  display: flex;
  align-items: center;
  gap: 5px;
}
.sg-detail-btn { align-self: flex-start; height: 34px; padding: 0 16px; margin-top: 2px; }

/* ---------- 筛选空 / 空态引导卡 ---------- */
.sg-filter-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 40px;
  color: var(--sg-brown-3);
  font-size: 13px;
}
.sg-empty-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 40px 24px;
}
.sg-empty-card .empty-art {
  width: 88px;
  height: 88px;
  border-radius: 22px;
  background: linear-gradient(135deg, rgba(169, 207, 232, 0.45), rgba(185, 223, 200, 0.45));
  display: flex;
  align-items: center;
  justify-content: center;
  color: #5f93b8;
  margin-bottom: 14px;
}
.sg-empty-card h3 { margin: 0 0 6px; font-family: var(--sg-font-round); font-size: 18px; color: var(--sg-brown); }
.sg-empty-card p { margin: 0 0 18px; font-size: 13px; color: var(--sg-brown-2); }
.empty-actions { display: flex; gap: 10px; flex-wrap: wrap; justify-content: center; }

/* ---------- 右栏卡片 ---------- */
.sg-side-card { padding: 16px 18px; }

/* 本周负荷 */
.sg-load-list { display: flex; flex-direction: column; gap: 9px; }
.sg-load-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.load-label { width: 30px; font-size: 12px; color: var(--sg-brown-2); flex-shrink: 0; }
.load-track {
  flex: 1;
  height: 12px;
  border-radius: 999px;
  background: rgba(91, 70, 54, 0.07);
  overflow: hidden;
}
.load-bar {
  height: 100%;
  border-radius: 999px;
  transition: width 0.4s ease;
}
.load-val { width: 38px; text-align: right; font-size: 12px; color: var(--sg-brown-2); flex-shrink: 0; font-family: var(--sg-font-round); font-weight: 600; }

/* 甘特 */
.sg-gantt-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.gantt-nav {
  border: none;
  background: rgba(91, 70, 54, 0.06);
  color: var(--sg-brown-2);
  width: 28px;
  height: 28px;
  border-radius: 10px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.gantt-nav:hover { background: rgba(243, 167, 163, 0.25); color: var(--sg-brown); }
.gantt-range { font-family: var(--sg-font-round); font-size: 13px; font-weight: 700; color: var(--sg-brown); }
.sg-gantt-weekdays {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 4px;
  margin-bottom: 6px;
  padding-left: 84px;
}
.sg-gantt-weekdays span {
  text-align: center;
  font-size: 11px;
  color: var(--sg-brown-3);
  padding: 3px 0;
}
.sg-gantt-weekdays span.today { color: var(--sg-coral-deep); font-weight: 700; }
.sg-gantt-rows { display: flex; flex-direction: column; gap: 6px; }
.sg-gantt-row {
  display: flex;
  align-items: center;
  gap: 6px;
}
.gantt-rowhead {
  width: 84px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.gantt-dot { width: 9px; height: 9px; border-radius: 50%; flex-shrink: 0; }
.gantt-name {
  font-size: 12px;
  color: var(--sg-brown);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.gantt-cells {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 4px;
}
.gantt-cell {
  height: 30px;
  border-radius: 8px;
  background: rgba(91, 70, 54, 0.04);
  display: flex;
  align-items: center;
  justify-content: center;
}
.gantt-cell.today { background: rgba(243, 167, 163, 0.16); }
.task-capsule {
  background: var(--sg-coral);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  font-family: var(--sg-font-round);
  padding: 1px 7px;
  border-radius: 999px;
}
.gantt-nosched {
  font-size: 11px;
  color: var(--sg-brown-3);
  margin-left: 4px;
  flex-shrink: 0;
}

/* ---------- 横幅 ---------- */
.sg-banner {
  margin-top: 16px;
  padding: 14px 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  background: linear-gradient(135deg, rgba(185, 223, 200, 0.32), rgba(169, 207, 232, 0.28));
  flex-wrap: wrap;
}
.banner-left { display: flex; flex-direction: column; gap: 3px; }
.banner-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-family: var(--sg-font-round);
  font-size: 15px;
  font-weight: 700;
  color: var(--sg-brown);
}
.banner-time { font-size: 12px; color: var(--sg-brown-2); }

/* ---------- 表单外壳 ---------- */
.sg-mode-shell { padding: 4px 0 32px; }
.sg-back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: none;
  background: transparent;
  color: var(--sg-brown-2);
  font-size: 13px;
  cursor: pointer;
  margin-bottom: 12px;
  font-family: var(--sg-font-round);
}
.sg-back-link:hover { color: var(--sg-coral-deep); }
.sg-mode-body { animation: sg-fade 0.25s ease; }
@keyframes sg-fade { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: none; } }

/* ---------- 新建方式二选一 ---------- */
.sg-chooser-mask {
  position: fixed;
  inset: 0;
  z-index: 2200;
  background: rgba(91, 70, 54, 0.28);
  backdrop-filter: blur(3px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  animation: sg-fade 0.18s ease;
}
.sg-chooser {
  width: min(680px, 100%);
  padding: 26px 26px 20px;
  border-radius: 24px;
  background: linear-gradient(180deg, rgba(255, 251, 244, 0.98), rgba(250, 243, 232, 0.98));
  box-shadow: 0 24px 60px rgba(91, 70, 54, 0.24);
  border: 1px solid rgba(255, 255, 255, 0.7);
}
.sg-chooser-title {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 21px;
  font-weight: 700;
  color: var(--sg-brown);
  text-align: center;
}
.sg-chooser-sub {
  margin: 6px 0 20px;
  text-align: center;
  font-size: 13px;
  color: var(--sg-brown-2);
}
.sg-chooser-cards {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.sg-chooser-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  padding: 20px 20px 18px;
  text-align: left;
  cursor: pointer;
  font-family: var(--sg-font);
  transition: transform 0.16s ease, box-shadow 0.16s ease, border-color 0.16s ease;
  border: 1.5px solid transparent;
}
.sg-chooser-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 16px 34px rgba(91, 70, 54, 0.14);
  border-color: rgba(243, 167, 163, 0.5);
}
.sg-chooser-card b {
  font-family: var(--sg-font-round);
  font-size: 16px;
  color: var(--sg-brown);
}
.chooser-icon {
  width: 42px;
  height: 42px;
  border-radius: 14px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
}
.chooser-icon.manual { background: linear-gradient(135deg, var(--sg-sky), var(--sg-sky-deep)); box-shadow: 0 6px 14px rgba(127, 179, 214, 0.35); }
.chooser-icon.ai { background: linear-gradient(135deg, var(--sg-coral), var(--sg-tangerine)); box-shadow: 0 6px 14px rgba(232, 141, 136, 0.32); }
.chooser-desc {
  font-size: 12.5px;
  line-height: 1.65;
  color: var(--sg-brown-2);
}
.sg-chooser-cancel {
  display: block;
  margin: 18px auto 0;
  border: none;
  background: transparent;
  color: var(--sg-brown-3);
  font-size: 13px;
  cursor: pointer;
  font-family: var(--sg-font-round);
  padding: 6px 12px;
  border-radius: 10px;
}
.sg-chooser-cancel:hover { color: var(--sg-brown); background: rgba(91, 70, 54, 0.05); }

/* ---------- 响应式 ---------- */
@media (max-width: 1024px) {
  .sg-stat-row { grid-template-columns: repeat(2, 1fr); }
  .sg-plan-grid { flex-direction: column; }
  .sg-plan-right { width: 100%; }
}
@media (max-width: 560px) {
  .sg-stat-row { grid-template-columns: 1fr; }
  .sg-card-art { width: 96px; }
  .sg-gantt-weekdays { padding-left: 64px; }
  .gantt-rowhead { width: 64px; }
  .sg-chooser-cards { grid-template-columns: 1fr; }
}
</style>
