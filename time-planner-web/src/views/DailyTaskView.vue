<template>
  <div class="daily-page">
    <el-alert v-if="isFuture" type="info" show-icon :closable="false"
              title="这是未来日期的任务，勾选表示已提前完成；补记时间将记到今天"
              style="margin-bottom: 12px" />

    <!-- 概览卡：日期胶囊 + 完成率环 + 时长负荷 + 连续打卡 -->
    <div class="overview">
      <div class="nav">
        <el-button circle @click="shiftDate(-1)">
          <el-icon><ArrowLeft /></el-icon>
        </el-button>
        <div class="date-pill">
          <div class="dp-md">{{ date.substring(5) }}</div>
          <div class="dp-wd">{{ weekdayOf(date) }}</div>
        </div>
        <el-button circle @click="shiftDate(1)">
          <el-icon><ArrowRight /></el-icon>
        </el-button>
        <el-button v-if="date !== todayStr()" size="small" round @click="goToday">今天</el-button>
        <el-date-picker
          v-model="date"
          type="date"
          value-format="YYYY-MM-DD"
          style="width: 140px"
          :clearable="false"
          @change="reload"
        />
      </div>

      <div class="ring-box">
        <svg viewBox="0 0 84 84" class="ring">
          <circle cx="42" cy="42" r="36" class="ring-bg" />
          <circle cx="42" cy="42" r="36" class="ring-val" :stroke-dasharray="ringDash" />
        </svg>
        <div class="ring-text">
          <div class="ring-num">{{ today.completionRate ?? 0 }}<span class="ring-unit">%</span></div>
          <div class="ring-label">完成率</div>
        </div>
      </div>

      <div class="load">
        <div class="load-nums">
          预计 <b>{{ loadStat.total }}</b> · 已完成 <b>{{ loadStat.done }}</b> · 剩余
          <b>{{ loadStat.remain }}</b> 分钟
        </div>
        <div class="load-bar">
          <div class="load-fill" :style="{ width: loadPercent + '%' }" />
        </div>
        <div class="load-done">{{ today.done || 0 }}/{{ today.total || 0 }} 项</div>
      </div>

      <div class="streak">
        <span class="streak-fire">🔥</span>
        <div>
          <div class="streak-num">{{ stats.currentStreak || 0 }} 天</div>
          <div class="streak-label">连续打卡</div>
        </div>
      </div>

      <div class="spacer" />
      <el-button type="primary" round @click="openCreate">
        <el-icon style="margin-right: 4px"><Plus /></el-icon>新增任务
      </el-button>
    </div>

    <!-- 近 7 天可点条 + 月视图入口 -->
    <WeekStrip :history="stats.history" :current="date" @select="onSelectDate" @open-month="goCalendar" />

    <!-- 任务卡片（按来源分组） -->
    <TaskCardList
      :tasks="list"
      :loading="loading"
      :recorded-blocks="recordedBlocks"
      @toggle="onToggle"
      @skip="onSkip"
      @restore="onRestore"
      @record="openRecord"
      @edit="openEdit"
      @delete="onDelete"
      @defer="openDefer"
      @split="openSplit"
      @shorten="openShorten"
    />

    <!-- 新增 / 编辑 -->
    <el-dialog v-model="dialog" :title="editingId ? '编辑任务' : '新增任务'" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务">
          <el-input v-model="form.title" maxlength="200" placeholder="例如：高数第三章习题" />
        </el-form-item>
        <el-form-item label="预估">
          <el-input-number
            v-model="form.estMinutes"
            :min="1"
            :max="1440"
            :step="10"
            controls-position="right"
            style="width: 160px"
          />
          <span class="unit">分钟</span>
        </el-form-item>
        <el-form-item label="优先级">
          <el-radio-group v-model="form.priority">
            <el-radio :value="1">核心</el-radio>
            <el-radio :value="2">重要</el-radio>
            <el-radio :value="3">可选</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 打卡后补记时间（可选，不影响打卡状态） -->
    <el-dialog
      v-model="recordDialog"
      :title="editingBlockId ? '编辑补记时间' : '补记时间'"
      width="420px"
    >
      <el-form label-width="72px">
        <el-form-item label="任务">
          <span class="record-task">{{ recordTask?.title }}</span>
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="recordForm.categoryId" style="width: 100%" placeholder="选择分类">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期">
          <span>{{ recordForm.date }}</span>
        </el-form-item>
        <el-form-item label="时间">
          <el-time-picker
            v-model="recordForm.startTime"
            format="HH:mm"
            value-format="HH:mm"
            placeholder="开始"
            style="width: 45%"
          />
          <span class="time-sep">至</span>
          <el-time-picker
            v-model="recordForm.endTime"
            format="HH:mm"
            value-format="HH:mm"
            placeholder="结束"
            style="width: 45%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="recordForm.note" maxlength="200" placeholder="选填，默认使用任务标题" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="recordDialog = false">取消</el-button>
        <el-button type="primary" :loading="recordSaving" @click="submitRecord">保存</el-button>
      </template>
    </el-dialog>

    <!-- 顺延任务：选目标日期并展示目标日容量影响 -->
    <el-dialog v-model="deferDialog" title="顺延任务" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务">
          <span>{{ deferTask?.title }}</span>
        </el-form-item>
        <el-form-item label="顺延到">
          <el-date-picker v-model="deferTarget" type="date" value-format="YYYY-MM-DD"
                          :disabled-date="isPastDate" placeholder="选择目标日期" style="width: 100%" />
        </el-form-item>
      </el-form>
      <div v-if="deferImpact" class="impact-preview">
        <div>目标日：{{ deferTarget }}</div>
        <div>目标日已有任务：{{ deferImpact.existing }} 分钟</div>
        <div>本任务时长：{{ deferTask?.estMinutes }} 分钟</div>
        <div :class="{ over: deferImpact.over }">
          顺延合计：<b>{{ deferImpact.total }}</b> 分钟
          <span v-if="deferImpact.cap">（当日容量约 {{ deferImpact.cap }} 分钟）</span>
        </div>
        <el-alert v-if="deferImpact.over" type="warning" show-icon :closable="false"
                  title="顺延将导致目标日超出常规容量，建议拆分或缩短。" style="margin-top: 8px" />
      </div>
      <template #footer>
        <el-button @click="deferDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!deferTarget" :loading="actionLoading" @click="submitDefer">确认顺延</el-button>
      </template>
    </el-dialog>

    <!-- 拆分任务（仅手工任务） -->
    <el-dialog v-model="splitDialog" title="拆分任务" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务">
          <span>{{ splitTask?.title }}（{{ splitTask?.estMinutes }} 分钟）</span>
        </el-form-item>
        <el-form-item label="分段时长">
          <div class="split-rows">
            <div v-for="(m, i) in splitParts" :key="i" class="split-row">
              <el-input-number v-model="splitParts[i]" :min="10" :max="splitTask?.estMinutes" :step="10" size="small" />
              <span class="unit">分钟</span>
              <el-button v-if="splitParts.length > 2" link type="danger" size="small" @click="splitParts.splice(i, 1)">删除</el-button>
            </div>
            <el-button size="small" @click="splitParts.push(30)">+ 添加一段</el-button>
          </div>
        </el-form-item>
        <el-form-item label="合计">
          <span :class="{ over: splitSum !== splitTask?.estMinutes }">{{ splitSum }} 分钟</span>
          <span v-if="splitSum !== splitTask?.estMinutes" class="hint">（与原时长不一致，以分段为准）</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="splitDialog = false">取消</el-button>
        <el-button type="primary" :loading="actionLoading" @click="submitSplit">确认拆分</el-button>
      </template>
    </el-dialog>

    <!-- 缩短任务时长 -->
    <el-dialog v-model="shortenDialog" title="缩短任务时长" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务">
          <span>{{ shortenTask?.title }}</span>
        </el-form-item>
        <el-form-item label="当前时长">
          <span>{{ shortenTask?.estMinutes }} 分钟</span>
        </el-form-item>
        <el-form-item label="缩短为">
          <el-input-number v-model="shortenMinutes" :min="10" :max="(shortenTask?.estMinutes || 30) - 10" :step="10" />
          <span class="unit">分钟</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shortenDialog = false">取消</el-button>
        <el-button type="primary" :loading="actionLoading" @click="submitShorten">确认缩短</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listDailyTasks,
  getDailyStats,
  createDailyTask,
  updateDailyTask,
  changeDailyTaskStatus,
  deleteDailyTask,
  deferDailyTask,
  splitDailyTask,
  shortenDailyTask
} from '../api/dailyTask'
import { createTimeBlock, listTimeBlocks, updateTimeBlock } from '../api/timeBlock'
import { listCategories } from '../api/category'
import { useUserStore } from '../stores/user'
import {
  createRecordDraft,
  createEditDraft,
  buildRecordNote,
  parseTaskId,
  validateRecordForm,
  buildTimeBlockPayload
} from '../utils/taskTimeRecord'
import WeekStrip from './daily/WeekStrip.vue'
import TaskCardList from './daily/TaskCardList.vue'

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const weekdayOf = d => WEEK[new Date(`${d}T00:00:00`).getDay()]

/** 支持从下发结果页跳转：/daily-task?date=yyyy-MM-dd，非法或缺失回退今天 */
const resolveInitialDate = () => {
  const query = useRoute().query.date
  return typeof query === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(query) ? query : todayStr()
}

const router = useRouter()
const date = ref(resolveInitialDate())
const list = ref([])
const stats = ref({ todayStats: {}, currentStreak: 0, history: [] })
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const editingId = ref(null)

const form = reactive({ title: '', estMinutes: 30, priority: 2 })

const recordDialog = ref(false)
const recordSaving = ref(false)
const recordTask = ref(null)
const categories = ref([])
const recordForm = reactive({ categoryId: null, date: '', startTime: '', endTime: '', note: '' })
const recordedBlocks = ref({})
const editingBlockId = ref(null)
const store = useUserStore()

const today = computed(() => stats.value.todayStats || {})
const isFuture = computed(() => date.value > todayStr())

/** 时长负荷：预计 / 已完成 / 剩余（分钟），由当日任务列表前端自算 */
const loadStat = computed(() => {
  const total = list.value.reduce((s, t) => s + (t.estMinutes || 0), 0)
  const done = list.value
    .filter(t => t.status === 'DONE')
    .reduce((s, t) => s + (t.estMinutes || 0), 0)
  return { total, done, remain: Math.max(total - done, 0) }
})
const loadPercent = computed(() =>
  loadStat.value.total ? Math.round((loadStat.value.done / loadStat.value.total) * 100) : 0
)

/** 完成率进度环：r=36，周长约 226.2 */
const RING_C = 2 * Math.PI * 36
const ringDash = computed(() => {
  const rate = Number(today.value.completionRate ?? 0)
  return `${(Math.min(rate, 100) / 100) * RING_C} ${RING_C}`
})

function shiftDate(n) {
  const d = new Date(`${date.value}T00:00:00`)
  d.setDate(d.getDate() + n)
  date.value = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
  reload()
}

function goToday() {
  date.value = todayStr()
  reload()
}

function onSelectDate(d) {
  date.value = d
  reload()
}

function goCalendar() {
  router.push('/daily-calendar')
}

async function reload() {
  loading.value = true
  try {
    const [tasks, stat] = await Promise.all([listDailyTasks(date.value), getDailyStats(date.value)])
    list.value = tasks
    stats.value = stat
  } finally {
    loading.value = false
  }
  await loadRecorded()
}

/** 载入当日补记时间块，按 source 中的任务 ID 建立映射，用于按钮态与编辑回填 */
async function loadRecorded() {
  if (!store.hasPermission('timeblock:view')) {
    recordedBlocks.value = {}
    return
  }
  try {
    const blocks = await listTimeBlocks(date.value)
    const map = {}
    blocks.forEach(b => {
      const taskId = parseTaskId(b.source)
      if (taskId) {
        map[taskId] = b
      }
    })
    recordedBlocks.value = map
  } catch {
    recordedBlocks.value = {}
  }
}

function openCreate() {
  editingId.value = null
  form.title = ''
  form.estMinutes = 30
  form.priority = 2
  dialog.value = true
}

function openEdit(row) {
  editingId.value = row.id
  form.title = row.title
  form.estMinutes = row.estMinutes || 30
  form.priority = row.priority || 2
  dialog.value = true
}

async function submit() {
  if (!form.title.trim()) {
    ElMessage.warning('请填写任务标题')
    return
  }
  const payload = {
    taskDate: date.value,
    title: form.title.trim(),
    estMinutes: form.estMinutes,
    priority: form.priority
  }
  saving.value = true
  try {
    if (editingId.value) {
      await updateDailyTask(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await createDailyTask(payload)
      ElMessage.success('已添加')
    }
    dialog.value = false
    await reload()
  } finally {
    saving.value = false
  }
}

/** 点圆圈即打卡 / 撤销（≤ 2 次点击） */
async function onToggle(row, checked) {
  await changeDailyTaskStatus(row.id, checked ? 'DONE' : 'TODO')
  await reload()
}

async function onSkip(row) {
  await changeDailyTaskStatus(row.id, 'SKIPPED')
  ElMessage.success('已跳过')
  await reload()
}

async function onRestore(row) {
  await changeDailyTaskStatus(row.id, 'TODO')
  ElMessage.success('已恢复为待办')
  await reload()
}

async function onDelete(row) {
  await ElMessageBox.confirm(`删除任务「${row.title}」？`, '确认', { type: 'warning' })
  await deleteDailyTask(row.id)
  ElMessage.success('已删除')
  await reload()
}

/** 打卡成功后可选补记时间：只写时间记录，不回写任务 */
async function openRecord(row) {
  recordTask.value = row
  const block = recordedBlocks.value[row.id]
  editingBlockId.value = block ? block.id : null
  if (!categories.value.length) {
    categories.value = await listCategories()
  }
  Object.assign(
    recordForm,
    block ? createEditDraft(block) : createRecordDraft(row, categories.value, todayStr())
  )
  recordDialog.value = true
}

async function submitRecord() {
  const error = validateRecordForm(recordForm, todayStr())
  if (error) {
    ElMessage.warning(error)
    return
  }
  recordSaving.value = true
  try {
    const payload = buildTimeBlockPayload(recordForm, recordTask.value.id)
    payload.note = buildRecordNote(recordForm.note.trim() || recordTask.value.title)
    if (editingBlockId.value) {
      await updateTimeBlock(editingBlockId.value, payload)
      ElMessage.success('已更新补记时间')
    } else {
      const created = await createTimeBlock(payload)
      ElMessage.success(created.length > 1 ? `已记录，跨天拆分为 ${created.length} 条` : '已记入时间记录')
    }
    recordDialog.value = false
    await reload()
  } finally {
    recordSaving.value = false
  }
}

// ===================== 顺延 / 拆分 / 缩短 =====================

const isPastDate = d => {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return d.getTime() < today.getTime()
}

const actionLoading = ref(false)

// 顺延
const deferDialog = ref(false)
const deferTask = ref(null)
const deferTarget = ref('')
const deferImpact = computed(() => {
  if (!deferTask.value || !deferTarget.value) return null
  const existing = list.value
    .filter(t => t.taskDate === deferTarget.value && t.status !== 'SKIPPED')
    .reduce((s, t) => s + (t.estMinutes || 0), 0)
  const total = existing + (deferTask.value.estMinutes || 0)
  // 粗略容量估算：按每周投入换算日均，这里用 300 分钟作为常规日容量上限提示
  const cap = 300
  return { existing, total, cap, over: total > cap }
})

const openDefer = task => {
  deferTask.value = task
  deferTarget.value = ''
  deferDialog.value = true
}

const submitDefer = async () => {
  if (!deferTarget.value) return
  actionLoading.value = true
  try {
    await deferDailyTask(deferTask.value.id, deferTarget.value)
    ElMessage.success(`已顺延到 ${deferTarget.value}`)
    deferDialog.value = false
    await reload()
  } finally {
    actionLoading.value = false
  }
}

// 拆分（仅手工任务）
const splitDialog = ref(false)
const splitTask = ref(null)
const splitParts = ref([])
const splitSum = computed(() => splitParts.value.reduce((s, m) => s + (Number(m) || 0), 0))

const openSplit = task => {
  splitTask.value = task
  const half = Math.max(10, Math.round((task.estMinutes || 60) / 2 / 10) * 10)
  splitParts.value = [half, (task.estMinutes || 60) - half]
  splitDialog.value = true
}

const submitSplit = async () => {
  const parts = splitParts.value.map(m => Number(m)).filter(m => m >= 10)
  if (parts.length < 2) {
    ElMessage.warning('至少拆成 2 段，每段不少于 10 分钟')
    return
  }
  actionLoading.value = true
  try {
    await splitDailyTask(splitTask.value.id, parts)
    ElMessage.success(`已拆分为 ${parts.length} 段`)
    splitDialog.value = false
    await reload()
  } finally {
    actionLoading.value = false
  }
}

// 缩短
const shortenDialog = ref(false)
const shortenTask = ref(null)
const shortenMinutes = ref(30)

const openShorten = task => {
  shortenTask.value = task
  shortenMinutes.value = Math.max(10, (task.estMinutes || 60) - 30)
  shortenDialog.value = true
}

const submitShorten = async () => {
  const m = Number(shortenMinutes.value)
  if (m < 10 || m >= (shortenTask.value?.estMinutes || 0)) {
    ElMessage.warning('缩短后时长至少 10 分钟且小于当前时长')
    return
  }
  actionLoading.value = true
  try {
    await shortenDailyTask(shortenTask.value.id, m)
    ElMessage.success(`已缩短为 ${m} 分钟`)
    shortenDialog.value = false
    await reload()
  } finally {
    actionLoading.value = false
  }
}

onMounted(reload)
</script>

<style scoped>
.daily-page {
  max-width: 1080px;
}
.overview {
  display: flex;
  align-items: center;
  gap: 28px;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 18px 22px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.nav {
  display: flex;
  align-items: center;
  gap: 10px;
}
.date-pill {
  text-align: center;
  min-width: 64px;
}
.dp-md {
  font-size: 22px;
  font-weight: 700;
  color: #303133;
  line-height: 1.2;
}
.dp-wd {
  font-size: 12px;
  color: #909399;
}
.ring-box {
  position: relative;
  width: 84px;
  height: 84px;
  flex-shrink: 0;
}
.ring {
  width: 100%;
  height: 100%;
  transform: rotate(-90deg);
}
.ring-bg {
  fill: none;
  stroke: #ebeef5;
  stroke-width: 8;
}
.ring-val {
  fill: none;
  stroke: #409eff;
  stroke-width: 8;
  stroke-linecap: round;
  transition: stroke-dasharray 0.3s;
}
.ring-text {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.ring-num {
  font-size: 18px;
  font-weight: 700;
  color: #409eff;
  line-height: 1;
}
.ring-unit {
  font-size: 11px;
}
.ring-label {
  font-size: 11px;
  color: #909399;
  margin-top: 2px;
}
.load {
  min-width: 200px;
}
.load-nums {
  font-size: 13px;
  color: #606266;
}
.load-nums b {
  color: #303133;
}
.load-bar {
  height: 8px;
  border-radius: 4px;
  background: #f0f2f5;
  margin: 8px 0 6px;
  overflow: hidden;
}
.load-fill {
  height: 100%;
  border-radius: 4px;
  background: linear-gradient(90deg, #67c23a, #85ce61);
  transition: width 0.3s;
}
.load-done {
  font-size: 12px;
  color: #909399;
}
.streak {
  display: flex;
  align-items: center;
  gap: 10px;
}
.streak-fire {
  font-size: 26px;
}
.streak-num {
  font-size: 17px;
  font-weight: 700;
  color: #e6a23c;
  line-height: 1.2;
}
.streak-label {
  font-size: 12px;
  color: #909399;
}
.spacer {
  flex: 1;
}
.unit {
  margin-left: 8px;
  font-size: 13px;
  color: #909399;
}
.record-task {
  color: #303133;
}
.time-sep {
  margin: 0 8px;
  color: #909399;
}
.impact-preview {
  background: #f5f7fa;
  border-radius: 6px;
  padding: 10px 12px;
  font-size: 13px;
  color: #606266;
  line-height: 1.9;
}
.impact-preview .over { color: #f56c6c; }
.split-rows { display: flex; flex-direction: column; gap: 8px; }
.split-row { display: flex; align-items: center; gap: 8px; }
.split-row .unit { color: #909399; }
.over { color: #f56c6c; }
.hint { color: #909399; font-size: 12px; margin-left: 8px; }
</style>
