<template>
  <div class="tb-page">
    <!-- 标题行 -->
    <header class="page-head">
      <div class="head-text">
        <h1>时间记录</h1>
        <p>记录每一段专注，看见时间的流向。</p>
      </div>
    </header>

    <!-- 分类标签栏（通栏，右侧控件与下方今日时间汇总右缘齐平） -->
    <div class="cat-bar">
      <div class="cats">
        <button
          v-for="c in categories"
          :key="c.id"
          class="cat-chip"
          :class="{ active: c.id === activeCatId }"
          @click="selectCategory(c)"
        >
          <i class="dot" :style="{ background: c.color }" />
          {{ c.name }}
        </button>
        <span v-if="!categories.length" class="cats-empty">暂无分类</span>
      </div>
      <button class="cat-mgr" title="分类管理" @click="catDrawer = true">
        <SgIcon name="gear" :size="16" />
        <span>分类管理</span>
      </button>
      <div class="head-actions">
        <el-date-picker
          v-model="date"
          class="head-date"
          popper-class="sg-date-popper"
          style="width: 150px"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="选择日期"
          :clearable="false"
          :show-footer="false"
          @change="loadDay"
        />
        <button class="sg-btn ghost" @click="openCreate">手动补录</button>
      </div>
    </div>

    <div class="layout">
      <!-- 左栏 -->
      <div class="col-main">
        <!-- 计时器 -->
        <section class="sg-card timer-card">
          <TimerRing :elapsed-ms="elapsedMs" :running="timer.running">
            <template #label>
              <span class="ring-cat">{{ activeCat ? activeCat.name : '请选择分类' }}</span>
            </template>
          </TimerRing>

          <div class="timer-actions">
            <button class="sg-btn" :disabled="timer.running" @click="startTimer">{{ startLabel }}</button>
            <button class="sg-btn tangerine" :disabled="!timer.running" @click="pauseTimer">暂停</button>
            <button class="sg-btn mint" :disabled="elapsedSeconds < 60" @click="openSaveDialog">保存记录</button>
            <a class="reset-link" @click="resetTimer">重置</a>
          </div>
          <p class="timer-tip">计时只在前端累计，保存时按当前时刻倒推起止时间；不足 1 分钟无法保存。</p>
        </section>

        <!-- 今日时间块 -->
        <section class="sg-card card">
          <h3 class="sg-card-title">
            {{ dayLabel }}时间块
            <span class="title-sub">共 {{ blocks.length }} 条</span>
          </h3>

          <div v-if="sortedBlocks.length" class="timeline">
            <div class="timeline-track">
              <div v-for="b in sortedBlocks" :key="b.id" class="tl-item" @click="openEdit(b)">
                <i class="tl-dot" :style="{ background: b.categoryColor }" />
                <div class="tl-card" :style="{ background: hexToRgba(b.categoryColor, 0.35) }">
                  <div class="tl-time">{{ hhmm(b.startTime) }}</div>
                  <div class="tl-cat">{{ b.categoryName }}</div>
                  <div class="tl-dur">{{ fmtBlockDuration(b.durationMinutes) }}</div>
                </div>
              </div>
            </div>
          </div>
          <div v-else class="sg-empty">
            <SgIcon name="clock" :size="36" :stroke-width="1.4" />
            <span>{{ dayLabel }}还没有记录，点击「开始计时」或「手动补录」</span>
          </div>
        </section>
      </div>

      <!-- 右栏 -->
      <aside class="col-side">
        <!-- 今日时间汇总 -->
        <section class="sg-card card">
          <h3 class="sg-card-title">
            {{ dayLabel }}时间汇总
            <span class="title-sub">共 {{ summary.blockCount || 0 }} 条记录</span>
          </h3>

          <div v-if="legendItems.length" class="summary-body">
            <svg viewBox="0 0 140 140" class="donut">
              <circle cx="70" cy="70" r="52" fill="none" stroke="rgba(91,70,54,0.08)" stroke-width="20" />
              <circle
                v-for="s in donutSegments"
                :key="s.key"
                cx="70"
                cy="70"
                r="52"
                fill="none"
                :stroke="s.color"
                stroke-width="20"
                :stroke-dasharray="s.dash"
                :stroke-dashoffset="s.offset"
              />
            </svg>
            <ul class="legend">
              <li v-for="c in legendItems" :key="c.categoryId">
                <i :style="{ background: c.categoryColor }" />
                <span class="name">{{ c.categoryName }}</span>
                <b>{{ fmtLegendDuration(c.minutes) }}</b>
              </li>
            </ul>
          </div>
          <div v-else class="sg-empty">
            <SgIcon name="chart" :size="36" :stroke-width="1.4" />
            <span>{{ dayLabel }}还没有可统计的时长</span>
          </div>
        </section>

        <!-- 最近记录 -->
        <section class="sg-card card">
          <h3 class="sg-card-title">最近记录</h3>
          <ul v-if="recent.length" class="recent">
            <li v-for="b in recent" :key="b.id">
              <span class="ri"><SgIcon :name="recentIcon(b.categoryName)" :size="16" /></span>
              <div class="rt">
                <b>{{ b.note || b.categoryName }}</b>
                <span>{{ b.categoryName }} · {{ fmtBlockDuration(b.durationMinutes) }} · {{ monthDay(b.blockDate) }}</span>
              </div>
            </li>
          </ul>
          <div v-else class="sg-empty">
            <SgIcon name="notebook" :size="36" :stroke-width="1.4" />
            <span>近 7 天还没有记录</span>
          </div>
        </section>
      </aside>
    </div>

    <!-- 手动补录 / 编辑 -->
    <el-dialog
      v-model="dialog"
      class="sg-dialog"
      append-to-body
      :title="editingRow ? '编辑记录' : '手动补录'"
      width="420px"
    >
      <el-form label-width="64px">
        <el-form-item label="分类">
          <el-select v-model="form.categoryId" placeholder="选择分类" style="width: 100%">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始">
          <el-time-picker
            v-model="form.startTime"
            format="HH:mm"
            value-format="HH:mm"
            placeholder="开始时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="结束">
          <el-time-picker
            v-model="form.endTime"
            format="HH:mm"
            value-format="HH:mm"
            placeholder="结束时间"
            style="width: 100%"
          />
          <div v-if="crossDay" class="cross-tip">结束早于或等于开始，将记为次日；跨天由后端自动拆分</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" maxlength="50" placeholder="选填，最多 50 字" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dlg-footer">
          <button v-if="editingRow" class="sg-btn ghost danger" @click="onDelete">删除</button>
          <span class="spacer" />
          <button class="sg-btn ghost" @click="dialog = false">取消</button>
          <button class="sg-btn" :disabled="saving" @click="submit">{{ saving ? '保存中…' : '保存' }}</button>
        </div>
      </template>
    </el-dialog>

    <!-- 保存计时记录 -->
    <el-dialog v-model="saveDialog" class="sg-dialog" append-to-body title="保存这次专注" width="380px">
      <p class="save-tip">
        已计时 <b>{{ timerText }}</b>，{{ previewRange.start }} ~ {{ previewRange.end }}
      </p>
      <el-input v-model="saveNote" maxlength="50" show-word-limit placeholder="备注（选填，例如：复习高数第三章）" />
      <template #footer>
        <div class="dlg-footer">
          <button class="sg-btn ghost" @click="saveDialog = false">取消</button>
          <button class="sg-btn mint" :disabled="savingRecord" @click="confirmSave">
            {{ savingRecord ? '保存中…' : '保存' }}
          </button>
        </div>
      </template>
    </el-dialog>

    <!-- 分类管理 -->
    <el-drawer
      v-model="catDrawer"
      class="sg-drawer"
      modal-class="sg-drawer-modal"
      append-to-body
      title="分类管理"
      size="360px"
    >
      <p class="drawer-tip">颜色用于时间轴与汇总环；已被记录引用的分类无法删除。</p>
      <div v-for="c in categories" :key="c.id" class="cat-row">
        <el-color-picker v-model="c.color" size="small" @change="v => saveCategory(c, v)" />
        <span class="cat-name">{{ c.name }}</span>
        <button class="mini-link" @click="removeCategory(c)">删除</button>
      </div>

      <div class="cat-add">
        <el-input v-model="newCategory.name" maxlength="10" placeholder="新分类名称" />
        <el-color-picker v-model="newCategory.color" />
        <button class="sg-btn mint" @click="addCategory">添加</button>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '../utils/request'
import {
  listTimeBlocks,
  getSummary,
  createTimeBlock,
  updateTimeBlock,
  deleteTimeBlock
} from '../api/timeBlock'
import { listCategories, createCategory, updateCategory, deleteCategory } from '../api/category'
import SgIcon from '../components/sg/SgIcon.vue'
import TimerRing from '../components/time/TimerRing.vue'

const TIMER_KEY = 'sg-timer'
const DONUT_C = 2 * Math.PI * 52

const pad = n => String(n).padStart(2, '0')
const isoDate = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
const todayStr = () => isoDate(new Date())

// ---------- 日期与数据 ----------
const date = ref(todayStr())
const blocks = ref([])
const summary = ref({ totalMinutes: 0, blockCount: 0, unrecordedMinutes: 0, byCategory: [] })
const categories = ref([])
const activeCatId = ref(null)
const recent = ref([])

// ---------- 弹窗状态 ----------
const dialog = ref(false)
const saveDialog = ref(false)
const catDrawer = ref(false)
const saving = ref(false)
const savingRecord = ref(false)
const editingRow = ref(null)
const saveNote = ref('')
const form = reactive({ categoryId: null, startTime: '', endTime: '', note: '' })
const newCategory = reactive({ name: '', color: '#f3a7a3' })

// ---------- 计时器（纯前端，localStorage 持久化） ----------
const timer = reactive({ categoryId: null, startedAt: null, accumulatedMs: 0, running: false })
const nowTick = ref(Date.now())
let ticker = null

const elapsedMs = computed(() => {
  const running = timer.running && timer.startedAt ? nowTick.value - timer.startedAt : 0
  return Math.max(0, timer.accumulatedMs + running)
})
const elapsedSeconds = computed(() => Math.floor(elapsedMs.value / 1000))
const startLabel = computed(() => (elapsedMs.value > 0 ? '继续' : '开始计时'))
const activeCat = computed(() => categories.value.find(c => c.id === activeCatId.value) || null)
const timerText = computed(() => {
  const total = Math.floor(elapsedMs.value / 1000)
  const h = Math.floor(total / 3600)
  const m = Math.floor((total % 3600) / 60)
  const s = total % 60
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}分${pad(s)}秒`
})

// ---------- 展示派生 ----------
const isToday = computed(() => date.value === todayStr())
const dayLabel = computed(() => {
  if (isToday.value) return '今日'
  const [, m, d] = date.value.split('-')
  return `${Number(m)}月${Number(d)}日`
})

const sortedBlocks = computed(() =>
  [...blocks.value].sort((a, b) => String(a.startTime).localeCompare(String(b.startTime)))
)

const legendItems = computed(() => summary.value?.byCategory || [])

const donutSegments = computed(() => {
  const list = legendItems.value
  const total = list.reduce((s, c) => s + (c.minutes || 0), 0)
  if (!total) return []
  let acc = 0
  return list.map(c => {
    const len = ((c.minutes || 0) / total) * DONUT_C
    const seg = {
      key: c.categoryId,
      color: c.categoryColor || '#bfbfbf',
      dash: `${Math.max(len - 3, 1)} ${DONUT_C}`,
      offset: -acc
    }
    acc += len
    return seg
  })
})

// 保存计时时预计的起止时刻（分钟截断），打开弹窗时定格用于预览
const previewRange = ref({ start: '', end: '' })

// ---------- 格式化 ----------
const dtText = d =>
  `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
const hhmmText = d => `${pad(d.getHours())}:${pad(d.getMinutes())}`

function hhmm(v) {
  if (v instanceof Date) return `${pad(v.getHours())}:${pad(v.getMinutes())}`
  return String(v || '').replace('T', ' ').substring(11, 16)
}

function fmtBlockDuration(m) {
  const minutes = Number(m) || 0
  const h = Math.floor(minutes / 60)
  const mm = minutes % 60
  if (!h) return `${mm} 分钟`
  return mm ? `${h}h ${mm}m` : `${h}h`
}

function fmtLegendDuration(m) {
  const minutes = Number(m) || 0
  return minutes >= 60 ? `${(minutes / 60).toFixed(1)}h` : `${minutes} 分钟`
}

function monthDay(v) {
  const s = String(v || '').substring(0, 10)
  const [, m, d] = s.split('-')
  return m ? `${Number(m)}月${Number(d)}日` : s
}

function hexToRgba(hex, alpha) {
  const h = String(hex || '').replace('#', '')
  const full = h.length === 3 ? h.split('').map(c => c + c).join('') : h
  const num = parseInt(full, 16)
  if (full.length !== 6 || Number.isNaN(num)) return `rgba(169, 207, 232, ${alpha})`
  return `rgba(${(num >> 16) & 255}, ${(num >> 8) & 255}, ${num & 255}, ${alpha})`
}

function recentIcon(name) {
  const n = String(name || '')
  if (n.includes('学')) return 'book'
  if (n.includes('读')) return 'doc'
  if (/运动|跑|步/.test(n)) return 'flame'
  return 'clock'
}

// ---------- 数据加载 ----------
async function loadCategories() {
  try {
    const list = await listCategories()
    categories.value = [...(list || [])].sort((a, b) => (a.sort ?? 0) - (b.sort ?? 0))
  } catch {
    categories.value = []
  }
  if (!categories.value.some(c => c.id === activeCatId.value)) {
    activeCatId.value = categories.value.length ? categories.value[0].id : null
  }
  // 分类被删除后，正在计时的分类回落到当前选中分类（页面初始化时 timer.categoryId 为 null，不会触发）
  if (timer.categoryId != null && !categories.value.some(c => c.id === timer.categoryId)) {
    timer.categoryId = activeCatId.value
    persistTimer()
  }
}

async function loadDay() {
  const [bs, sm] = await Promise.allSettled([listTimeBlocks(date.value), getSummary(date.value)])
  blocks.value = bs.status === 'fulfilled' ? bs.value || [] : []
  summary.value = sm.status === 'fulfilled' ? sm.value || {} : {}
}

async function loadRecent() {
  const end = new Date()
  const start = new Date()
  start.setDate(end.getDate() - 6)
  try {
    const all = await request.get('/time-blocks', {
      params: { start: isoDate(start), end: isoDate(end) }
    })
    recent.value = [...(all || [])]
      .sort((a, b) => String(b.startTime).localeCompare(String(a.startTime)))
      .slice(0, 6)
  } catch {
    recent.value = []
  }
}

// ---------- 分类切换 ----------
async function selectCategory(c) {
  if (c.id === activeCatId.value) return
  if (elapsedMs.value > 0) {
    try {
      await ElMessageBox.confirm('当前计时尚未保存，切换后将清零，是否继续？', '切换分类', {
        confirmButtonText: '继续切换',
        cancelButtonText: '取消',
        type: 'warning',
        customClass: 'sg-msgbox'
      })
    } catch {
      return
    }
    clearTimer()
  }
  activeCatId.value = c.id
  timer.categoryId = c.id
  persistTimer()
}

// ---------- 计时器行为 ----------
function persistTimer() {
  if (timer.accumulatedMs === 0 && !timer.running) {
    localStorage.removeItem(TIMER_KEY)
    return
  }
  localStorage.setItem(
    TIMER_KEY,
    JSON.stringify({
      categoryId: timer.categoryId,
      startedAt: timer.startedAt,
      accumulatedMs: timer.accumulatedMs,
      running: timer.running
    })
  )
}

function restoreTimer() {
  try {
    const saved = JSON.parse(localStorage.getItem(TIMER_KEY) || 'null')
    if (!saved) return
    timer.accumulatedMs = Number(saved.accumulatedMs) || 0
    timer.running = !!saved.running && !!saved.startedAt
    timer.startedAt = timer.running ? Number(saved.startedAt) : null
    timer.categoryId = saved.categoryId ?? null
    if (!timer.running && timer.accumulatedMs === 0) {
      localStorage.removeItem(TIMER_KEY)
      return
    }
    if (categories.value.some(c => c.id === timer.categoryId)) {
      activeCatId.value = timer.categoryId
    } else if (categories.value.length) {
      timer.categoryId = activeCatId.value
    }
  } catch {
    localStorage.removeItem(TIMER_KEY)
  }
}

function clearTimer() {
  timer.accumulatedMs = 0
  timer.running = false
  timer.startedAt = null
  timer.categoryId = activeCatId.value
  localStorage.removeItem(TIMER_KEY)
}

function startTimer() {
  if (!activeCatId.value) {
    ElMessage.warning('请先在分类管理中添加一个分类')
    return
  }
  timer.categoryId = activeCatId.value
  timer.startedAt = Date.now()
  timer.running = true
  nowTick.value = Date.now()
  persistTimer()
}

function pauseTimer() {
  if (!timer.running || !timer.startedAt) return
  timer.accumulatedMs += Date.now() - timer.startedAt
  timer.running = false
  timer.startedAt = null
  persistTimer()
}

function resetTimer() {
  clearTimer()
  ElMessage.success('本次计时已重置')
}

function openSaveDialog() {
  if (elapsedMs.value < 60000) {
    ElMessage.warning('累计不足 1 分钟，无法保存')
    return
  }
  const end = new Date()
  end.setSeconds(0, 0)
  const start = new Date(end.getTime() - Math.floor(elapsedMs.value / 60000) * 60000)
  previewRange.value = { start: hhmmText(start), end: hhmmText(end) }
  saveNote.value = ''
  saveDialog.value = true
}

async function confirmSave() {
  if (!activeCatId.value) return
  const minutes = Math.floor(elapsedMs.value / 60000)
  const end = new Date()
  end.setSeconds(0, 0)
  const start = new Date(end.getTime() - minutes * 60000)

  savingRecord.value = true
  try {
    const created = await createTimeBlock({
      categoryId: activeCatId.value,
      startTime: dtText(start),
      endTime: dtText(end),
      note: saveNote.value.trim() || undefined
    })
    clearTimer()
    saveDialog.value = false
    ElMessage.success(created && created.length > 1 ? `已保存，跨天拆分为 ${created.length} 条` : '已保存')
    await Promise.all([loadDay(), loadRecent()])
  } catch {
    // 拦截器已弹出后端提示，这里保留计时状态，方便重置或调整
  } finally {
    savingRecord.value = false
  }
}

// ---------- 时间块录入 / 编辑 ----------
const crossDay = computed(
  () => !!form.startTime && !!form.endTime && form.endTime <= form.startTime
)

function nextDay(d) {
  const dt = new Date(d)
  dt.setDate(dt.getDate() + 1)
  return isoDate(dt)
}

function openCreate() {
  editingRow.value = null
  form.categoryId = activeCatId.value || (categories.value.length ? categories.value[0].id : null)
  form.startTime = ''
  form.endTime = ''
  form.note = ''
  dialog.value = true
}

function openEdit(row) {
  editingRow.value = row
  form.categoryId = row.categoryId
  form.startTime = hhmm(row.startTime)
  form.endTime = hhmm(row.endTime)
  form.note = row.note || ''
  dialog.value = true
}

async function submit() {
  if (!form.categoryId || !form.startTime || !form.endTime) {
    ElMessage.warning('请填写分类与时间')
    return
  }
  // 后端 @JsonFormat 要求 yyyy-MM-dd HH:mm（不带秒）
  const startTime = `${date.value} ${form.startTime}`
  const endTime = `${crossDay.value ? nextDay(date.value) : date.value} ${form.endTime}`
  const payload = { categoryId: form.categoryId, startTime, endTime, note: form.note }

  saving.value = true
  try {
    if (editingRow.value) {
      await updateTimeBlock(editingRow.value.id, payload)
      ElMessage.success('已更新')
    } else {
      const created = await createTimeBlock(payload)
      ElMessage.success(created && created.length > 1 ? `已记录，跨天拆分为 ${created.length} 条` : '已记录')
    }
    dialog.value = false
    await Promise.all([loadDay(), loadRecent()])
  } catch {
    // 拦截器已提示（如 1004 时间重叠）
  } finally {
    saving.value = false
  }
}

async function onDelete() {
  const row = editingRow.value
  if (!row) return
  try {
    await ElMessageBox.confirm(`删除 ${hhmm(row.startTime)}~${hhmm(row.endTime)} 的记录？`, '确认删除', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
      customClass: 'sg-msgbox'
    })
  } catch {
    return
  }
  try {
    await deleteTimeBlock(row.id)
    ElMessage.success('已删除')
    dialog.value = false
    await Promise.all([loadDay(), loadRecent()])
  } catch {
    // 拦截器已提示
  }
}

// ---------- 分类管理 ----------
async function addCategory() {
  const name = newCategory.name.trim()
  if (!name) {
    ElMessage.warning('请输入分类名称')
    return
  }
  try {
    await createCategory({ name, color: newCategory.color, sort: 99 })
    newCategory.name = ''
    ElMessage.success('已添加')
    await loadCategories()
  } catch {
    // 拦截器已提示
  }
}

async function saveCategory(c, color) {
  try {
    await updateCategory(c.id, { name: c.name, color, sort: c.sort })
    ElMessage.success('已保存')
    await Promise.all([loadCategories(), loadDay()])
  } catch {
    // 拦截器已提示
  }
}

async function removeCategory(c) {
  try {
    await ElMessageBox.confirm(`删除分类「${c.name}」？`, '确认删除', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
      customClass: 'sg-msgbox'
    })
  } catch {
    return
  }
  try {
    await deleteCategory(c.id)
    ElMessage.success('已删除')
    await loadCategories()
  } catch {
    // 拦截器已提示（分类被引用时后端拒绝）
  }
}

// ---------- 生命周期 ----------
onMounted(async () => {
  ticker = setInterval(() => {
    if (timer.running) nowTick.value = Date.now()
  }, 250)
  await loadCategories()
  restoreTimer()
  if (timer.categoryId == null) timer.categoryId = activeCatId.value
  await Promise.all([loadDay(), loadRecent()])
})

onBeforeUnmount(() => {
  if (ticker) clearInterval(ticker)
})
</script>

<style scoped>
.tb-page {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  max-width: 1400px;
  padding-bottom: 20px;
  font-family: var(--sg-font);
  color: var(--sg-brown);
}

/* ---------- 标题行 ---------- */
.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.page-head h1 {
  margin: 0 0 4px;
  font-family: var(--sg-font-round);
  font-size: 26px;
  font-weight: 700;
  color: var(--sg-brown);
}

.page-head p {
  margin: 0;
  font-size: 13px;
  color: var(--sg-brown-3);
}

/* 空间不足时日期区换行并保持右对齐 */
.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 0 0 auto;
  margin-left: auto;
}

.head-date {
  width: 150px;
}

/* ---------- 两栏 ---------- */
.layout {
  display: grid;
  grid-template-columns: 1.62fr 1fr;
  gap: 16px;
  align-items: start;
}

.col-main,
.col-side {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.card {
  padding: 18px;
}

.title-sub {
  margin-left: auto;
  font-family: var(--sg-font);
  font-size: 12px;
  font-weight: 500;
  color: var(--sg-brown-3);
}

/* ---------- 分类标签栏 ---------- */
.cat-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.cats {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 0 0 auto;
  max-width: 100%;
  padding: 4px 2px;
  overflow-x: auto;
  scrollbar-width: none;
}

.cats::-webkit-scrollbar {
  height: 0;
}

.cat-chip {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 16px;
  border: 1.5px solid rgba(91, 70, 54, 0.16);
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.72);
  font-family: var(--sg-font-round);
  font-size: 13.5px;
  font-weight: 700;
  color: var(--sg-brown-2);
  cursor: pointer;
  transition: transform 0.15s ease, background 0.15s ease, color 0.15s ease;
}

.cat-chip:hover {
  transform: translateY(-1px);
}

.cat-chip .dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.cat-chip.active {
  background: var(--sg-coral-deep);
  border-color: var(--sg-coral-deep);
  color: #fff;
  box-shadow: 0 4px 12px rgba(232, 141, 136, 0.3);
}

.cat-chip.active .dot {
  background: #fff !important;
}

.cats-empty {
  font-size: 12.5px;
  color: var(--sg-brown-3);
}

.cat-mgr {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 34px;
  padding: 0 14px;
  border: 1.5px solid rgba(91, 70, 54, 0.16);
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.72);
  font-family: var(--sg-font-round);
  font-size: 12.5px;
  font-weight: 700;
  color: var(--sg-brown-2);
  cursor: pointer;
}

.cat-mgr:hover {
  color: var(--sg-coral-deep);
}

/* ---------- 计时器 ---------- */
.timer-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 18px;
}

.ring-cat {
  font-family: var(--sg-font-round);
  font-size: 13px;
  font-weight: 700;
  color: var(--sg-brown-2);
}

.timer-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  justify-content: center;
}

.sg-btn.tangerine {
  background: var(--sg-tangerine-deep);
  box-shadow: 0 4px 12px rgba(233, 171, 85, 0.32);
}

.sg-btn:disabled {
  opacity: 0.42;
  cursor: not-allowed;
  transform: none;
  box-shadow: none;
  filter: none;
}

.reset-link {
  margin-left: 4px;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--sg-brown-3);
  cursor: pointer;
}

.reset-link:hover {
  color: var(--sg-coral-deep);
  text-decoration: underline;
}

.timer-tip {
  margin: 0;
  font-size: 11.5px;
  color: var(--sg-brown-3);
  text-align: center;
}

/* ---------- 时间块时间轴 ---------- */
.timeline {
  overflow-x: auto;
  padding-bottom: 4px;
  scrollbar-width: thin;
}

.timeline::-webkit-scrollbar {
  height: 4px;
}

.timeline-track {
  position: relative;
  display: flex;
  gap: 12px;
  min-width: max-content;
  padding: 4px 2px 2px;
}

.timeline-track::before {
  content: '';
  position: absolute;
  left: 6px;
  right: 6px;
  top: 9px;
  height: 2px;
  background: rgba(91, 70, 54, 0.12);
  border-radius: 2px;
}

.tl-item {
  position: relative;
  width: 118px;
  padding-top: 22px;
  cursor: pointer;
}

.tl-dot {
  position: absolute;
  top: 4px;
  left: 18px;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  box-shadow: 0 0 0 3px rgba(255, 251, 244, 0.9);
  z-index: 1;
}

.tl-card {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 12px;
  border-radius: var(--sg-radius);
  transition: transform 0.15s ease, box-shadow 0.15s ease;
}

.tl-item:hover .tl-card {
  transform: translateY(-2px);
  box-shadow: 0 6px 16px rgba(120, 90, 60, 0.12);
}

.tl-time {
  font-family: var(--sg-font-round);
  font-size: 15px;
  font-weight: 700;
  color: var(--sg-brown);
}

.tl-cat {
  font-size: 12.5px;
  color: var(--sg-brown-2);
}

.tl-dur {
  font-size: 11.5px;
  color: var(--sg-brown-3);
}

/* ---------- 汇总 ---------- */
.summary-body {
  display: flex;
  align-items: center;
  gap: 16px;
}

.donut {
  flex: 0 0 auto;
  width: 132px;
  height: 132px;
  transform: rotate(-90deg);
}

.legend {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
  min-width: 0;
}

.legend li {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--sg-brown-2);
}

.legend li i {
  flex: 0 0 auto;
  width: 9px;
  height: 9px;
  border-radius: 50% 50% 50% 3px;
  transform: rotate(-20deg);
}

.legend .name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.legend b {
  font-weight: 700;
  color: var(--sg-brown);
}

/* ---------- 最近记录 ---------- */
.recent {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.recent li {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.5);
}

.recent .ri {
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 10px;
  background: rgba(169, 207, 232, 0.26);
  color: var(--sg-sky-deep);
}

.recent .rt {
  flex: 1;
  min-width: 0;
}

.recent .rt b {
  display: block;
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  color: var(--sg-brown);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent .rt span {
  font-size: 11.5px;
  color: var(--sg-brown-3);
}

/* ---------- 弹窗 / 抽屉内容 ---------- */
.cross-tip {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--sg-tangerine-deep);
}

.dlg-footer {
  display: flex;
  align-items: center;
  gap: 10px;
  justify-content: flex-end;
}

.dlg-footer .spacer {
  flex: 1;
}

.sg-btn.danger {
  color: var(--sg-coral-deep);
}

.save-tip {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--sg-brown-2);
}

.save-tip b {
  color: var(--sg-brown);
}

.drawer-tip {
  margin: 0 0 12px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--sg-brown-3);
}

.cat-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  margin-bottom: 8px;
  background: rgba(255, 255, 255, 0.55);
  border-radius: 14px;
}

.cat-name {
  flex: 1;
  font-size: 13.5px;
  color: var(--sg-brown);
}

.mini-link {
  border: none;
  background: transparent;
  font-size: 12px;
  font-weight: 700;
  color: var(--sg-coral-deep);
  cursor: pointer;
}

.cat-add {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed rgba(91, 70, 54, 0.14);
}

/* ---------- Element Plus 圆角 / 奶油白 ---------- */
/* 日期选择与手动补录高度对齐分类管理按钮（34px） */
.head-actions :deep(.el-date-editor.el-input) {
  height: 34px;
  --el-input-height: 34px;
}

.head-actions :deep(.el-input__wrapper) {
  height: 34px;
  min-height: 34px;
  padding: 0 12px;
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.72);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.16) inset;
}

.head-actions :deep(.el-input__prefix) {
  color: #b08a6b;
}

.head-actions :deep(.el-input__inner) {
  height: 34px;
  line-height: 34px;
}

.head-actions .sg-btn {
  height: 34px;
  padding: 0 14px;
  font-size: 13px;
}

:deep(.el-dialog) {
  border-radius: var(--sg-radius);
  background: var(--sg-card-solid);
}

:deep(.el-input__wrapper),
:deep(.el-select__wrapper) {
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.85);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.14) inset;
}

:deep(.el-textarea__inner) {
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.85);
}

:deep(.el-drawer) {
  background: var(--sg-cream);
}

/* ---------- 窄屏 ---------- */
@media (max-width: 992px) {
  .layout {
    grid-template-columns: 1fr;
  }
}
</style>

<style>
/* 弹窗 / 抽屉 / 确认框：统一 18px 圆角（Element Plus 默认值需显式覆盖） */
.sg-dialog,
.sg-drawer,
.sg-msgbox {
  --el-border-radius-base: 18px;
}

.el-dialog.sg-dialog {
  border-radius: 18px;
  background: #fffbf4;
  font-family: var(--sg-font);
}

.el-dialog.sg-dialog .el-dialog__header {
  padding: 18px 20px 8px;
}

.el-dialog.sg-dialog .el-dialog__title {
  font-family: var(--sg-font-round);
  font-size: 16px;
  font-weight: 700;
  color: #5b4636;
}

.el-dialog.sg-dialog .el-dialog__footer {
  padding: 8px 20px 18px;
}

.el-drawer.sg-drawer {
  border-radius: 18px 0 0 18px;
  background: #f7efe2;
  font-family: var(--sg-font);
}

.el-drawer.sg-drawer .el-drawer__header {
  margin-bottom: 8px;
  font-family: var(--sg-font-round);
  font-weight: 700;
  color: #5b4636;
}

.el-drawer.sg-drawer .el-drawer__body {
  padding: 0 18px 18px;
}

/* 抽屉遮罩从顶栏下方开始，保证顶部全局导航始终可见 */
.el-overlay.sg-drawer-modal {
  top: 64px;
}

/* 弹层已挂到 body，输入类控件样式在此处补齐（scoped 的 :deep 不再命中） */
.el-dialog.sg-dialog .el-input__wrapper,
.el-dialog.sg-dialog .el-select__wrapper,
.el-drawer.sg-drawer .el-input__wrapper {
  border-radius: 18px;
  background: rgba(255, 251, 244, 0.85);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.14) inset;
}

.el-dialog.sg-dialog .el-textarea__inner {
  border-radius: 18px;
  background: rgba(255, 251, 244, 0.85);
}

.el-message-box.sg-msgbox {
  border-radius: 18px;
  background: #fffbf4;
  font-family: var(--sg-font);
}

.el-message-box.sg-msgbox .el-message-box__title {
  font-family: var(--sg-font-round);
  color: #5b4636;
}

/* ---------- 日期选择器弹层：奶油纸纹 + 珊瑚粉选中 ---------- */
.sg-date-popper.el-popper {
  padding: 0;
  background-color: rgba(255, 251, 244, 0.96);
  background-image: radial-gradient(circle at 18% 12%, rgba(243, 167, 163, 0.09), transparent 52%),
    radial-gradient(circle at 84% 88%, rgba(169, 207, 232, 0.09), transparent 55%);
  border: 1.5px solid rgba(91, 70, 54, 0.12);
  border-radius: 18px;
  box-shadow: 0 14px 34px rgba(120, 90, 60, 0.18);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  font-family: var(--sg-font);
}

.sg-date-popper .el-popper__arrow::before {
  background: rgba(255, 251, 244, 0.96);
  border: 1.5px solid rgba(91, 70, 54, 0.12);
}

.sg-date-popper .el-picker-panel {
  position: relative;
  overflow: hidden;
  border: none;
  border-radius: 18px;
  background: transparent;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}

/* 角落樱花贴纸（内联 SVG，不新增图片文件），低透明度且不拦截点击 */
.sg-date-popper .el-picker-panel::before,
.sg-date-popper .el-picker-panel::after {
  content: '';
  position: absolute;
  z-index: 0;
  pointer-events: none;
  background-repeat: no-repeat;
  background-size: contain;
  opacity: 0.45;
}

.sg-date-popper .el-picker-panel::before {
  left: 6px;
  bottom: 6px;
  width: 24px;
  height: 24px;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 40'%3E%3Cg fill='%23f3a7a3'%3E%3Ccircle cx='20' cy='11' r='5.6'/%3E%3Ccircle cx='28.5' cy='17' r='5.6'/%3E%3Ccircle cx='25.3' cy='27' r='5.6'/%3E%3Ccircle cx='14.7' cy='27' r='5.6'/%3E%3Ccircle cx='11.5' cy='17' r='5.6'/%3E%3C/g%3E%3Ccircle cx='20' cy='20' r='3.2' fill='%23f6c98c'/%3E%3C/svg%3E");
  opacity: 0.35;
}

.sg-date-popper .el-picker-panel::after {
  right: 8px;
  top: 6px;
  width: 30px;
  height: 30px;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 40'%3E%3Cpath d='M6 34c6-2 9-7 12-12' fill='none' stroke='%239cc9a8' stroke-width='1.6' stroke-linecap='round'/%3E%3Cg fill='%23f8cdbc'%3E%3Ccircle cx='26' cy='12' r='4.4'/%3E%3Ccircle cx='32' cy='16.5' r='4.4'/%3E%3Ccircle cx='30' cy='23.5' r='4.4'/%3E%3Ccircle cx='22' cy='23.5' r='4.4'/%3E%3Ccircle cx='20' cy='16.5' r='4.4'/%3E%3C/g%3E%3Ccircle cx='26' cy='18' r='2.6' fill='%23f3a7a3'/%3E%3C/svg%3E");
  opacity: 0.32;
}

.sg-date-popper .el-picker-panel__body {
  position: relative;
  z-index: 1;
  padding: 2px 10px 10px;
}

/* 顶部导航行：月份标题 + 暖棕描边翻页箭头 */
.sg-date-popper .el-date-picker__header {
  margin: 10px 4px 2px;
  padding: 0 2px;
}

.sg-date-popper .el-date-picker__header-label {
  font-family: var(--sg-font-round);
  font-size: 14px;
  font-weight: 700;
  color: var(--sg-brown);
}

.sg-date-popper .el-date-picker__header-label:hover {
  color: var(--sg-coral-deep);
}

.sg-date-popper .el-picker-panel__icon-btn {
  width: 24px;
  height: 24px;
  margin-top: 2px;
  color: #b08a6b;
  border-radius: 10px;
  transition: background 0.15s ease, color 0.15s ease;
}

.sg-date-popper .el-picker-panel__icon-btn:hover {
  color: var(--sg-coral-deep);
  background: rgba(243, 167, 163, 0.2);
}

.sg-date-popper .el-picker-panel__icon-btn svg {
  width: 14px;
  height: 14px;
}

/* 星期表头 */
.sg-date-popper .el-date-table th {
  padding: 6px 0;
  border-bottom: none;
  font-size: 12px;
  font-weight: 600;
  color: #b39a86;
}

/* 日期网格 */
.sg-date-popper .el-date-table td {
  padding: 3px 0;
}

.sg-date-popper .el-date-table td .el-date-table-cell {
  height: 32px;
  padding: 0;
}

.sg-date-popper .el-date-table-cell__text {
  width: 32px;
  height: 32px;
  margin: 0 auto;
  border-radius: 18px;
  font-size: 12.5px;
  font-weight: 600;
  line-height: 32px;
  color: var(--sg-brown);
  transition: background 0.15s ease, color 0.15s ease;
}

.sg-date-popper .el-date-table td.prev-month .el-date-table-cell__text,
.sg-date-popper .el-date-table td.next-month .el-date-table-cell__text {
  color: #cdbfae;
}

.sg-date-popper .el-date-table td.available:hover .el-date-table-cell__text {
  color: var(--sg-brown);
  background: rgba(243, 167, 163, 0.24);
}

.sg-date-popper .el-date-table td.disabled .el-date-table-cell__text {
  color: #ddd2c6;
  background: transparent;
}

/* 今天（含今天被选中）：珊瑚粉实心圆角圆 + 白字 + 双层柔和投影 */
.sg-date-popper .el-date-table td.today .el-date-table-cell__text {
  font-weight: 700;
  color: #fff;
  background: var(--sg-coral-deep);
  box-shadow: 0 4px 12px rgba(232, 141, 136, 0.34), 0 0 0 4px rgba(243, 167, 163, 0.16);
}

/* 选中但不是今天：只描一个珊瑚粉圆圈，字色保持深棕 */
.sg-date-popper .el-date-table td.current:not(.today):not(.disabled) .el-date-table-cell__text {
  box-sizing: border-box;
  font-weight: 700;
  color: var(--sg-brown);
  background: transparent;
  border: 1.5px solid var(--sg-coral-deep);
  box-shadow: 0 0 0 3px rgba(243, 167, 163, 0.14);
}

</style>
