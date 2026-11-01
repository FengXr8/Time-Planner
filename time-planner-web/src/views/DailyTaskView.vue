<template>
  <div>
    <h3 class="page-title">每日清单</h3>

    <el-alert v-if="isFuture" type="info" show-icon :closable="false"
              title="这是未来日期的任务，勾选表示已提前完成；补记时间将记到今天"
              style="margin-bottom: 12px" />

    <!-- 日期切换 + 当日统计 + 近 7 天 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <div class="toolbar">
        <el-date-picker
          v-model="date"
          type="date"
          value-format="YYYY-MM-DD"
          style="width: 160px"
          @change="reload"
        />
        <div class="stats">
          <span>完成 <b>{{ today.done }} / {{ today.total }}</b></span>
          <el-divider direction="vertical" />
          <span>完成率 <b>{{ rateText }}</b></span>
          <el-divider direction="vertical" />
          <span>连续打卡 <b>{{ stats.currentStreak || 0 }}</b> 天</span>
        </div>
        <div class="spacer" />
        <el-button type="primary" @click="openCreate">新增任务</el-button>
      </div>

      <div class="week">
        <el-tooltip v-for="d in stats.history" :key="d.date" :content="tipOf(d)" placement="top">
          <div class="dot-wrap">
            <span class="dot" :class="dotClass(d)" />
            <span class="dot-date">{{ shortDate(d.date) }}</span>
          </div>
        </el-tooltip>
      </div>
    </el-card>

    <!-- 当日清单 -->
    <el-card shadow="never">
      <el-table v-loading="loading" :data="list" style="width: 100%">
        <el-table-column label="完成" width="70">
          <template #default="{ row }">
            <el-checkbox
              :model-value="row.status === 'DONE'"
              :disabled="row.status === 'SKIPPED'"
              @change="v => onToggle(row, v)"
            />
          </template>
        </el-table-column>
        <el-table-column label="任务" min-width="220">
          <template #default="{ row }">
            <span :class="{ done: row.status === 'DONE', skipped: row.status === 'SKIPPED' }">
              {{ row.title }}
            </span>
            <el-tag v-if="row.source === 'PLAN'" size="small" effect="plain" style="margin-left: 8px">
              计划
            </el-tag>
            <el-tag v-if="row.status === 'SKIPPED'" size="small" type="info" style="margin-left: 8px">
              已跳过
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="预估" width="100">
          <template #default="{ row }">
            {{ row.estMinutes ? row.estMinutes + ' 分钟' : '—' }}
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="90">
          <template #default="{ row }">{{ priorityText(row.priority) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="280">
          <template #default="{ row }">
            <el-button
              v-if="row.status !== 'SKIPPED' && row.status !== 'DONE'"
              link
              type="info"
              size="small"
              @click="onSkip(row)"
            >
              跳过
            </el-button>
            <el-button v-else-if="row.status === 'SKIPPED'" link type="primary" size="small" @click="onRestore(row)">
              取消跳过
            </el-button>
            <el-button
              v-if="row.status === 'DONE'"
              link
              type="success"
              size="small"
              @click="openRecord(row)"
            >
              {{ recordedBlocks[row.id] ? '编辑补记' : '补记时间' }}
            </el-button>
            <template v-if="row.source === 'MANUAL'">
              <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="onDelete(row)">删除</el-button>
            </template>
          </template>
        </el-table-column>
        <template #empty>这一天还没有任务，点右上角「新增任务」开始</template>
      </el-table>
    </el-card>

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
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listDailyTasks,
  getDailyStats,
  createDailyTask,
  updateDailyTask,
  changeDailyTaskStatus,
  deleteDailyTask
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

const PRIORITY_TEXT = { 1: '核心', 2: '重要', 3: '可选' }

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

/** 支持从下发结果页跳转：/daily-task?date=yyyy-MM-dd，非法或缺失回退今天 */
const resolveInitialDate = () => {
  const query = useRoute().query.date
  return typeof query === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(query) ? query : todayStr()
}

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
const rateText = computed(() => `${today.value.completionRate ?? 0}%`)
const isFuture = computed(() => date.value > todayStr())

function priorityText(p) {
  return PRIORITY_TEXT[p] || '—'
}

function shortDate(d) {
  return String(d || '').substring(5)
}

function dotClass(d) {
  if (!d || !d.total) return 'none'
  return d.success ? 'ok' : 'bad'
}

function tipOf(d) {
  if (!d || !d.total) return `${d.date} 无任务`
  return `${d.date} 完成 ${d.done}/${d.total}${d.success ? '（达标）' : ''}`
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

/** 勾选即打卡，取消勾选即撤销（≤ 2 次点击） */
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

onMounted(reload)
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
}
.stats {
  font-size: 13px;
  color: #606266;
}
.stats b {
  color: #303133;
}
.spacer {
  flex: 1;
}
.week {
  display: flex;
  align-items: center;
  gap: 18px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid #f2f2f2;
}
.dot-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  cursor: default;
}
.dot {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: #dcdfe6;
}
.dot.ok {
  background: #67c23a;
}
.dot.bad {
  background: #f56c6c;
}
.dot.none {
  background: #dcdfe6;
}
.dot-date {
  font-size: 12px;
  color: #909399;
}
.done {
  text-decoration: line-through;
  color: #909399;
}
.skipped {
  color: #c0c4cc;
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
</style>
