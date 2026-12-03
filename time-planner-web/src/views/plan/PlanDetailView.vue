<template>
  <div class="pd-page" v-loading="loading">
    <!-- 面包屑 -->
    <nav class="pd-crumb">
      <button class="crumb-link" type="button" @click="$emit('back')">学习计划</button>
      <span class="crumb-sep">/</span>
      <span class="crumb-current">{{ plan?.title || '…' }}</span>
    </nav>

    <!-- 横幅卡 -->
    <section class="sg-card pd-banner">
      <div class="pd-banner-art" :class="artClass">
        <img :src="artUrl" alt="" @error="onArtError" />
      </div>
      <div class="pd-banner-main">
        <div class="pd-banner-top">
          <h2 class="pd-title">{{ plan?.title }}</h2>
          <span v-if="plan" class="sg-tag" :class="'tag-' + plan.status">{{ statusText }}</span>
        </div>
        <p class="pd-subtitle">{{ subtitle }}</p>
        <div class="pd-banner-actions">
          <button
            v-if="canEdit"
            class="sg-btn ghost pd-edit-btn"
            type="button"
            @click="onEdit"
          ><SgIcon name="edit" :size="15" /> 编辑</button>
          <el-dropdown trigger="click" popper-class="sg-dropdown" @command="onMenuCmd">
            <button class="sg-more-btn" type="button"><SgIcon name="more" :size="18" /></button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  v-for="it in menuItems"
                  :key="it.cmd"
                  :command="it.cmd"
                  :divided="it.danger"
                >
                  <span :style="{ color: it.danger ? '#d9736f' : '' }">{{ it.label }}</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
    </section>

    <!-- 状态提示区：GENERATING / FAILED / DRAFT -->
    <div v-if="showHint" class="sg-card pd-hint" :class="'hint-' + plan?.status">
      <template v-if="plan?.status === 'GENERATING'">
        <span class="pd-hint-icon spin"><SgIcon name="sunflower" :size="22" /></span>
        <div class="pd-hint-text">
          <b>正在生成你的学习计划…</b>
          <p>AI 正在拆分目标与排期，完成后会自动来到可编辑状态。</p>
        </div>
        <button class="sg-btn ghost" type="button" @click="emitCmd('generating')">查看生成进度</button>
      </template>
      <template v-else-if="plan?.status === 'FAILED'">
        <span class="pd-hint-icon fail"><SgIcon name="bell" :size="22" /></span>
        <div class="pd-hint-text">
          <b>生成失败了</b>
          <p>可以重试生成，或回到列表用表单重新创建。</p>
        </div>
        <div class="pd-hint-actions">
          <button class="sg-btn" type="button" @click="emitCmd('generating')">重试生成</button>
          <button class="sg-btn ghost" type="button" @click="$emit('back')">返回列表</button>
        </div>
      </template>
      <template v-else-if="plan?.status === 'DRAFT'">
        <span class="pd-hint-icon draft"><SgIcon name="edit" :size="22" /></span>
        <div class="pd-hint-text">
          <b>这是一份草稿</b>
          <p>可以编辑阶段与任务，确认下发后才会生成每日排期与进度。</p>
        </div>
        <button class="sg-btn" type="button" @click="onEdit">编辑 / 预览</button>
      </template>
    </div>

    <!-- 进度信息行（GENERATING/FAILED 无；DRAFT 无） -->
    <section v-if="showProgressRow" class="sg-card pd-progress">
      <div class="pd-prog-meta">
        <span class="pd-meta-item"><SgIcon name="check" :size="15" /> 已完成 {{ progress.doneCount }} / {{ progress.dispensedCount }} 项任务</span>
        <span class="pd-meta-item"><SgIcon name="calendar" :size="15" /> 开始日期：{{ fmtDate(progress.firstDate) }}</span>
        <span class="pd-meta-item"><SgIcon name="target" :size="15" /> 目标日期：{{ fmtDate(plan?.deadline) }}</span>
      </div>
      <div class="pd-prog-row">
        <div class="pd-prog-track">
          <div class="pd-prog-bar" :class="{ mint: plan?.status === 'COMPLETED' }"
               :style="{ width: (progress.completionRate ?? 0) + '%' }"></div>
        </div>
        <span class="pd-prog-pct">{{ progress.completionRate ?? 0 }}%</span>
      </div>
    </section>

    <!-- 两栏：阶段任务列表 + 右栏 -->
    <div v-if="showPhases" class="pd-grid">
      <section class="pd-left">
        <div class="pd-phases">
          <article
            v-for="ph in phasesWithState"
            :key="ph.id"
            class="sg-card pd-phase"
            :class="'phase-' + ph.state"
          >
            <header class="pd-phase-head" @click="togglePhase(ph.id)">
              <span class="pd-phase-name">{{ ph.name }}</span>
              <span class="sg-tag" :class="'phase-tag-' + ph.state">{{ ph.stateText }}</span>
              <span class="pd-phase-count">{{ ph.doneCount }} / {{ ph.tasks.length }} 项任务</span>
              <SgIcon :name="ph.expanded ? 'chevron-down' : 'chevron-right'" :size="16" class="pd-phase-chev" />
            </header>
            <p v-if="ph.expanded && ph.goal" class="pd-phase-goal">阶段目标：{{ ph.goal }}</p>
            <div v-show="ph.expanded" class="pd-phase-tasks">
              <div
                v-for="t in ph.tasks"
                :key="t.id"
                class="pd-task"
                :class="{ done: isDone(t), pending: isPending(t), clickable: canClickTask(t) }"
                @click="onTaskClick(t)"
              >
                <span class="pd-check" :class="{ checked: isDone(t) }">
                  <SgIcon v-if="isDone(t)" name="check" :size="13" />
                </span>
                <span class="pd-task-title" :title="isPending(t) ? '未排期' : ''">{{ t.title }}</span>
                <span class="pd-task-min">约 {{ t.estMinutes }} 分钟</span>
              </div>
              <div v-if="!ph.tasks.length" class="pd-phase-empty">该阶段暂无任务</div>
            </div>
          </article>
        </div>
      </section>

      <aside v-if="showRight" class="pd-right">
        <!-- 接下来 -->
        <div class="sg-card pd-side-card">
          <h3 class="sg-card-title"><SgIcon name="spark" :size="16" /> 接下来</h3>
          <div v-if="nextTask" class="pd-next">
            <div class="pd-next-title">{{ nextTask.title }}</div>
            <div class="pd-next-meta"><SgIcon name="clock" :size="14" /> 预计用时 {{ nextTask.estMinutes }} 分钟</div>
            <button class="sg-btn pd-next-btn" type="button" @click="goDaily(nextTask.date)">
              开始学习 <SgIcon name="arrow-right" :size="15" />
            </button>
          </div>
          <div v-else class="pd-empty">{{ nextEmptyText }}</div>
        </div>

        <!-- 本周计划 -->
        <div class="sg-card pd-side-card">
          <h3 class="sg-card-title"><SgIcon name="calendar" :size="16" /> 本周计划</h3>
          <div class="pd-week-head">
            <span v-for="d in weekDays" :key="d.iso" :class="{ today: d.iso === todayIso }">{{ d.label }}</span>
          </div>
          <div v-if="weekTaskDays.length" class="pd-week-list">
            <div v-for="d in weekTaskDays" :key="d.iso" class="pd-week-day">
              <div class="pd-week-date">{{ d.label }} {{ d.day }}</div>
              <div class="pd-week-bars">
                <div
                  v-for="t in d.tasks"
                  :key="t.planTaskId"
                  class="pd-week-bar"
                  :class="{ done: t.status === 'DONE' }"
                  @click="goDaily(d.iso)"
                >
                  <span class="pd-bar-title">{{ t.title }}</span>
                  <span class="pd-bar-min">约{{ t.estMinutes }}分钟</span>
                </div>
              </div>
            </div>
          </div>
          <div v-else class="pd-empty">本周暂无排期</div>
        </div>
      </aside>
    </div>

    <!-- 底部：完整排期时间线（折叠，默认收起） -->
    <section v-if="showTimeline" class="sg-card pd-timeline-card">
      <header class="pd-tl-head" @click="tlExpanded = !tlExpanded">
        <h3 class="sg-card-title"><SgIcon name="notebook" :size="16" /> 完整排期时间线</h3>
        <SgIcon :name="tlExpanded ? 'chevron-down' : 'chevron-right'" :size="18" class="pd-tl-chev" />
      </header>
      <div v-show="tlExpanded" class="pd-tl-body">
        <PlanScheduleTimeline v-if="plan" :plan="plan" />
      </div>
    </section>

    <!-- 参数调整 + 重新排期弹窗（CONFIRMED / PAUSED 编辑入口） -->
    <el-dialog v-model="adjustDialog" title="调整并重新排期" width="420px">
      <el-form label-width="88px">
        <el-form-item label="截止日期">
          <el-date-picker v-model="form.deadline" type="date" value-format="YYYY-MM-DD"
                          :disabled-date="isPastDate" style="width: 100%" />
        </el-form-item>
        <el-form-item label="每周投入">
          <el-input-number v-model="form.weeklyHours" :min="0.5" :max="70" :step="0.5"
                           controls-position="right" style="width: 160px" />
          <span class="pd-unit">小时</span>
        </el-form-item>
      </el-form>
      <div class="pd-hint-text-sm">
        {{ plan?.status === 'PAUSED'
          ? '该计划处于暂停状态，重新排期会同时恢复计划并补回未来清单。'
          : '调整后会把延期任务放回待排并重新装填，已下发的任务不受影响。' }}
      </div>
      <template #footer>
        <el-button @click="adjustDialog = false">取消</el-button>
        <el-button type="primary" :loading="redispatching" @click="submitAdjust">保存并重排</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getPlan, getPlanProgress, getPlanSchedule, updatePlanParams, redispatchPlan } from '../../api/plan'
import SgIcon from '../../components/sg/SgIcon.vue'
import PlanScheduleTimeline from './PlanScheduleTimeline.vue'
import examArt from '../../assets/plan-art-exam.webp'
import skillArt from '../../assets/plan-art-skill.webp'

const props = defineProps({
  planId: { type: [Number, String], required: true },
  refreshKey: { type: Number, default: 0 }
})
const emit = defineEmits(['back', 'command', 'replan', 'updated'])

const router = useRouter()
const plan = ref(null)
const progress = ref(null)
const schedule = ref(null)
const loading = ref(false)
const tlExpanded = ref(false)
const expandedPhases = ref(new Set())

const adjustDialog = ref(false)
const redispatching = ref(false)
const form = ref({ deadline: '', weeklyHours: 10 })

const STATUS_TEXT = {
  DRAFT: '草稿', CONFIRMED: '已确认', PAUSED: '已暂停',
  COMPLETED: '已完成', FAILED: '生成失败', GENERATING: '生成中'
}
const GOAL_TYPE_TEXT = { EXAM: '应试备考', SKILL: '技能练习' }
const WEEK_LABELS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
const SILENT = { silentError: true }

const pad = n => String(n).padStart(2, '0')
const isoDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
const fmtDate = s => (s ? String(s).slice(0, 10) : '—')
const todayIso = isoDate(new Date())

const statusText = computed(() => STATUS_TEXT[plan.value?.status] || plan.value?.status || '')
const subtitle = computed(() => {
  const type = GOAL_TYPE_TEXT[plan.value?.goalType] || ''
  const subs = Array.isArray(plan.value?.subjects) ? plan.value.subjects.filter(Boolean) : []
  return subs.length ? `${type} · ${subs.join('、')}` : type
})
const artClass = computed(() => (plan.value?.goalType === 'EXAM' ? 'art-exam' : 'art-skill'))
const artUrl = computed(() => (plan.value?.goalType === 'EXAM' ? examArt : skillArt))
const onArtError = e => { e.target.style.display = 'none' }

const isActive = computed(() => ['CONFIRMED', 'PAUSED', 'COMPLETED'].includes(plan.value?.status))
const showHint = computed(() => ['GENERATING', 'FAILED', 'DRAFT'].includes(plan.value?.status))
const showProgressRow = computed(() => isActive.value && !!progress.value)
const showPhases = computed(() => isActive.value || plan.value?.status === 'DRAFT')
const showRight = computed(() => isActive.value)
const showTimeline = computed(() => isActive.value)
const canEdit = computed(() => ['DRAFT', 'CONFIRMED', 'PAUSED'].includes(plan.value?.status))

// 三点菜单：显隐与列表页更多菜单一致（编辑入口已移到右上角按钮）
const menuItems = computed(() => {
  const items = []
  const s = plan.value?.status
  if (s === 'DRAFT') {
    items.push({ label: '确认下发', cmd: 'confirm' })
    items.push({ label: '复制', cmd: 'copy' })
  }
  if (s === 'CONFIRMED') {
    items.push({ label: '滚动重排', cmd: 'replan' })
    items.push({ label: '暂停', cmd: 'pause' })
    items.push({ label: '标记完成', cmd: 'complete' })
  }
  if (s === 'PAUSED') {
    items.push({ label: '恢复', cmd: 'resume' })
    items.push({ label: '标记完成', cmd: 'complete' })
  }
  if (['DRAFT', 'GENERATING', 'FAILED'].includes(s)) {
    items.push({ label: '删除', cmd: 'delete', danger: true })
  }
  return items
})

const emitCmd = cmd => { if (plan.value) emit('command', cmd, plan.value) }
const onMenuCmd = cmd => {
  if (cmd === 'replan') {
    emit('replan', plan.value)
    return
  }
  emitCmd(cmd)
}
const onEdit = () => {
  if (!plan.value) return
  if (plan.value.status === 'DRAFT') {
    emit('command', 'preview', plan.value)
  } else if (['CONFIRMED', 'PAUSED'].includes(plan.value.status)) {
    openAdjust()
  }
}

// ---------- 数据加载：并发 + schedule 失败不阻塞 ----------
async function load() {
  loading.value = true
  const [planRes, progRes, schedRes] = await Promise.allSettled([
    getPlan(props.planId),
    getPlanProgress(props.planId, SILENT),
    getPlanSchedule(props.planId, SILENT)
  ])
  plan.value = planRes.status === 'fulfilled' ? planRes.value : null
  progress.value = progRes.status === 'fulfilled' ? progRes.value : null
  schedule.value = schedRes.status === 'fulfilled' ? schedRes.value : null
  initPhaseExpand()
  loading.value = false
}

// schedule 任务索引：planTaskId -> { date, status }
const taskMap = computed(() => {
  const m = {}
  if (!schedule.value) return m
  for (const day of schedule.value.days || []) {
    for (const t of day.tasks || []) {
      m[t.planTaskId] = { date: fmtDate(day.date), status: t.status }
    }
  }
  for (const t of schedule.value.delayed || []) {
    m[t.planTaskId] = { date: fmtDate(t.dispensedDate) || null, status: t.status }
  }
  for (const t of schedule.value.pending || []) {
    m[t.planTaskId] = { date: null, status: t.status }
  }
  return m
})

const isDone = t => t?.status === 'DONE'
const isPending = t => ['PENDING', 'CUT', 'ARCHIVED'].includes(t?.status)
const canClickTask = t => isActive.value && !isPending(t)
const dispensedDateOf = t => taskMap.value[t.id]?.date || todayIso
const onTaskClick = t => {
  if (!canClickTask(t)) return
  goDaily(dispensedDateOf(t))
}
const goDaily = date => {
  if (date) router.push({ path: '/daily-task', query: { date } })
}

// 阶段状态推导 + 默认展开「进行中」阶段
const phasesWithState = computed(() => {
  const list = (plan.value?.phases || []).slice().sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0))
  return list.map(ph => {
    const tasks = ph.tasks || []
    const doneCount = tasks.filter(isDone).length
    let state, stateText
    if (tasks.length && doneCount === tasks.length) { state = 'done'; stateText = '已完成' }
    else if (doneCount > 0) { state = 'doing'; stateText = '进行中' }
    else { state = 'todo'; stateText = '未开始' }
    return {
      ...ph,
      tasks,
      doneCount,
      state,
      stateText,
      expanded: expandedPhases.value.has(ph.id)
    }
  })
})
function initPhaseExpand() {
  const next = new Set()
  const phases = plan.value?.phases || []
  const doing = phases.find(ph => (ph.tasks || []).some(isDone) && !(ph.tasks || []).every(isDone))
  if (doing) next.add(doing.id)
  expandedPhases.value = next
}
const togglePhase = id => {
  const next = new Set(expandedPhases.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedPhases.value = next
}

// 右栏「接下来」：>= 今天、status != DONE 的最早 DISPENSED 任务
const nextTask = computed(() => {
  const days = (schedule.value?.days || []).filter(d => fmtDate(d.date) >= todayIso)
  for (const day of days) {
    const t = (day.tasks || []).find(x => x.status !== 'DONE')
    if (t) return { ...t, date: fmtDate(day.date) }
  }
  return null
})
const nextEmptyText = computed(() => {
  const any = (schedule.value?.days || []).some(d => (d.tasks || []).length)
  return any ? '已全部完成，太棒了！' : '今日暂无安排'
})

// 右栏「本周计划」
const weekDays = computed(() => {
  const now = new Date()
  const ws = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  ws.setDate(ws.getDate() - ((ws.getDay() + 6) % 7))
  return Array.from({ length: 7 }, (_, i) => {
    const d = new Date(ws)
    d.setDate(ws.getDate() + i)
    return { iso: isoDate(d), label: WEEK_LABELS[i], day: d.getDate() }
  })
})
const weekTaskDays = computed(() => {
  const isoSet = new Set(weekDays.value.map(d => d.iso))
  const labelByIso = {}
  const dayByIso = {}
  weekDays.value.forEach(d => { labelByIso[d.iso] = d.label; dayByIso[d.iso] = d.day })
  const out = []
  for (const day of schedule.value?.days || []) {
    const iso = fmtDate(day.date)
    if (isoSet.has(iso) && (day.tasks || []).length) {
      out.push({ iso, label: labelByIso[iso], day: dayByIso[iso], tasks: day.tasks })
    }
  }
  return out.sort((a, b) => (a.iso < b.iso ? -1 : 1))
})

// ---------- 参数调整弹窗（迁移自 PlanProgressCard） ----------
const isPastDate = d => {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return d.getTime() <= today.getTime()
}
const openAdjust = () => {
  form.value.deadline = plan.value?.deadline || ''
  form.value.weeklyHours = Number(plan.value?.weeklyHours ?? 10)
  adjustDialog.value = true
}
const submitAdjust = async () => {
  if (!form.value.deadline) {
    ElMessage.warning('请填写截止日期')
    return
  }
  redispatching.value = true
  try {
    await updatePlanParams(props.planId, { deadline: form.value.deadline, weeklyHours: form.value.weeklyHours })
    const result = await redispatchPlan(props.planId)
    ElMessage.success(`已重新排期：排入 ${result.dispensedCount} 条`)
    adjustDialog.value = false
    await load()
    emit('updated')
  } catch {
    /* 拦截器已提示 */
  } finally {
    redispatching.value = false
  }
}

watch(() => props.planId, load)
watch(() => props.refreshKey, load)
onMounted(load)
</script>

<style scoped>
.pd-page {
  position: relative;
  min-height: 100%;
  padding: 4px 2px 32px;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}

/* 面包屑 */
.pd-crumb {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  font-size: 13px;
  font-family: var(--sg-font-round);
}
.crumb-link {
  border: none;
  background: transparent;
  color: var(--sg-brown-2);
  cursor: pointer;
  font-family: inherit;
  padding: 0;
}
.crumb-link:hover { color: var(--sg-coral-deep); }
.crumb-sep { color: var(--sg-brown-3); }
.crumb-current { color: var(--sg-brown); font-weight: 600; }

/* 横幅卡 */
.pd-banner {
  display: flex;
  overflow: hidden;
  margin-bottom: 16px;
}
.pd-banner-art {
  position: relative;
  width: 168px;
  flex-shrink: 0;
  min-height: 132px;
  background: linear-gradient(135deg, #fbeedb, #f4dfc6);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.pd-banner-art.art-exam { background: linear-gradient(135deg, #fbe4d6, #f6d0b8); }
.pd-banner-art.art-skill { background: linear-gradient(135deg, #e0f0e6, #c8e6d4); }
.pd-banner-art img { width: 100%; height: 100%; object-fit: cover; display: block; }
.pd-banner-main {
  flex: 1;
  min-width: 0;
  padding: 18px 22px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.pd-banner-top {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.pd-title {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 22px;
  font-weight: 700;
  color: var(--sg-brown);
  word-break: break-word;
}
.pd-subtitle {
  margin: 0;
  font-size: 13px;
  color: var(--sg-brown-2);
}
.pd-banner-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: auto;
}
.pd-edit-btn { height: 34px; padding: 0 16px; }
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

/* 状态标签（复用列表页同款） */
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

/* 状态提示区 */
.pd-hint {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 22px 24px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.pd-hint.hint-GENERATING { background: linear-gradient(135deg, rgba(246, 201, 140, 0.28), rgba(255, 251, 244, 0.8)); }
.pd-hint.hint-FAILED { background: linear-gradient(135deg, rgba(229, 155, 155, 0.25), rgba(255, 251, 244, 0.8)); }
.pd-hint.hint-DRAFT { background: linear-gradient(135deg, rgba(169, 207, 232, 0.28), rgba(255, 251, 244, 0.8)); }
.pd-hint-icon {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.pd-hint.hint-GENERATING .pd-hint-icon { background: rgba(246, 201, 140, 0.5); color: #b9761f; }
.pd-hint.hint-FAILED .pd-hint-icon { background: rgba(229, 155, 155, 0.45); color: #b5544f; }
.pd-hint.hint-DRAFT .pd-hint-icon { background: rgba(169, 207, 232, 0.5); color: #4a7ba0; }
.pd-hint-icon.spin { animation: pd-spin 2.4s linear infinite; }
@keyframes pd-spin { to { transform: rotate(360deg); } }
.pd-hint-text { flex: 1; min-width: 200px; }
.pd-hint-text b { font-family: var(--sg-font-round); font-size: 16px; color: var(--sg-brown); }
.pd-hint-text p { margin: 3px 0 0; font-size: 13px; color: var(--sg-brown-2); }
.pd-hint-actions { display: flex; gap: 10px; flex-wrap: wrap; }

/* 进度信息行 */
.pd-progress { padding: 18px 22px; margin-bottom: 16px; }
.pd-prog-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 22px;
  margin-bottom: 12px;
  font-size: 13px;
  color: var(--sg-brown-2);
}
.pd-meta-item { display: inline-flex; align-items: center; gap: 6px; }
.pd-prog-row { display: flex; align-items: center; gap: 14px; }
.pd-prog-track {
  flex: 1;
  height: 14px;
  border-radius: 999px;
  background: rgba(91, 70, 54, 0.08);
  overflow: hidden;
}
.pd-prog-bar {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--sg-coral), var(--sg-tangerine));
  transition: width 0.4s ease;
}
.pd-prog-bar.mint { background: linear-gradient(90deg, var(--sg-mint), #7cc29a); }
.pd-prog-pct { font-family: var(--sg-font-round); font-size: 18px; font-weight: 700; color: var(--sg-brown); flex-shrink: 0; }

/* 两栏 */
.pd-grid { display: flex; gap: 16px; align-items: flex-start; }
.pd-left { flex: 1; min-width: 0; }
.pd-right { width: 340px; flex-shrink: 0; display: flex; flex-direction: column; gap: 16px; }
.pd-phases { display: flex; flex-direction: column; gap: 14px; }
.pd-phase { padding: 0; overflow: hidden; }
.pd-phase-head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 15px 18px;
  cursor: pointer;
  user-select: none;
}
.pd-phase-name {
  font-family: var(--sg-font-round);
  font-size: 16px;
  font-weight: 700;
  color: var(--sg-brown);
}
.pd-phase-count { margin-left: auto; font-size: 12.5px; color: var(--sg-brown-2); }
.pd-phase-chev { color: var(--sg-brown-3); flex-shrink: 0; }
.phase-tag-done { background: rgba(185, 223, 200, 0.5); color: #3f7d5a; }
.phase-tag-doing { background: rgba(243, 167, 163, 0.4); color: #c25a56; }
.phase-tag-todo { background: rgba(91, 70, 54, 0.08); color: var(--sg-brown-3); }
.pd-phase.phase-done { background: linear-gradient(180deg, rgba(185, 223, 200, 0.22), var(--sg-card)); }
.pd-phase.phase-todo { opacity: 0.92; }
.pd-phase-goal {
  margin: 0;
  padding: 0 18px 8px;
  font-size: 12.5px;
  color: var(--sg-brown-3);
}
.pd-phase-tasks { padding: 4px 14px 14px; display: flex; flex-direction: column; gap: 4px; }
.pd-task {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: 12px;
  transition: background 0.15s ease;
}
.pd-task.clickable { cursor: pointer; }
.pd-task.clickable:hover { background: rgba(243, 167, 163, 0.12); }
.pd-check {
  width: 18px;
  height: 18px;
  border-radius: 5px;
  border: 1.6px solid rgba(91, 70, 54, 0.28);
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: #fff;
  color: #fff;
}
.pd-task.done .pd-check { background: var(--sg-mint-deep); border-color: var(--sg-mint-deep); }
.pd-task-title {
  flex: 1;
  min-width: 0;
  font-size: 13.5px;
  color: var(--sg-brown);
  line-height: 1.45;
  word-break: break-word;
}
.pd-task.done .pd-task-title { color: var(--sg-brown-3); text-decoration: line-through; }
.pd-task.pending .pd-task-title { color: var(--sg-brown-3); }
.pd-task-min { font-size: 12px; color: var(--sg-brown-3); flex-shrink: 0; }
.pd-phase-empty { padding: 12px; text-align: center; color: var(--sg-brown-3); font-size: 12.5px; }

/* 右栏 */
.pd-side-card { padding: 16px 18px; }
.pd-next { display: flex; flex-direction: column; gap: 8px; }
.pd-next-title { font-family: var(--sg-font-round); font-size: 15px; font-weight: 700; color: var(--sg-brown); line-height: 1.4; }
.pd-next-meta { display: inline-flex; align-items: center; gap: 5px; font-size: 12.5px; color: var(--sg-brown-2); }
.pd-next-btn { align-self: flex-start; height: 36px; padding: 0 18px; margin-top: 4px; }
.pd-empty {
  padding: 22px 8px;
  text-align: center;
  font-size: 13px;
  color: var(--sg-brown-3);
}
.pd-week-head {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 2px;
  margin-bottom: 10px;
}
.pd-week-head span {
  text-align: center;
  font-size: 11.5px;
  color: var(--sg-brown-3);
  padding: 4px 0;
  border-radius: 8px;
}
.pd-week-head span.today { background: var(--sg-coral); color: #fff; font-weight: 700; }
.pd-week-list { display: flex; flex-direction: column; gap: 8px; }
.pd-week-date { font-size: 12px; color: var(--sg-brown-2); margin-bottom: 3px; font-weight: 600; }
.pd-week-bars { display: flex; flex-direction: column; gap: 5px; }
.pd-week-bar {
  border-radius: 10px;
  padding: 6px 10px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  background: linear-gradient(90deg, rgba(169, 207, 232, 0.55), rgba(169, 207, 232, 0.25));
  transition: transform 0.12s ease;
}
.pd-week-bar:hover { transform: translateX(2px); }
.pd-week-bar.done { background: linear-gradient(90deg, rgba(185, 223, 200, 0.65), rgba(185, 223, 200, 0.3)); }
.pd-bar-title { font-size: 12px; color: var(--sg-brown); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pd-bar-min { font-size: 11px; color: var(--sg-brown-2); flex-shrink: 0; }

/* 底部时间线折叠卡 */
.pd-timeline-card { margin-top: 16px; padding: 0; overflow: hidden; }
.pd-tl-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 15px 18px;
  cursor: pointer;
  user-select: none;
}
.pd-tl-head .sg-card-title { margin: 0; }
.pd-tl-chev { color: var(--sg-brown-3); }
.pd-tl-body { padding: 0 18px 18px; }

.pd-unit { margin-left: 8px; color: var(--sg-brown-2); font-size: 13px; }
.pd-hint-text-sm { margin-top: 4px; font-size: 12px; color: var(--sg-brown-3); line-height: 1.6; }

/* 响应式 */
@media (max-width: 1024px) {
  .pd-grid { flex-direction: column; }
  .pd-right { width: 100%; }
}
@media (max-width: 560px) {
  .pd-banner { flex-direction: column; }
  .pd-banner-art { width: 100%; min-height: 120px; }
}
</style>
