<template>
  <div>
    <h3 class="page-title">每日清单</h3>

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
        <el-table-column label="操作" width="210">
          <template #default="{ row }">
            <el-button
              v-if="row.status !== 'SKIPPED'"
              link
              type="info"
              size="small"
              @click="onSkip(row)"
            >
              跳过
            </el-button>
            <el-button v-else link type="primary" size="small" @click="onRestore(row)">
              恢复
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
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listDailyTasks,
  getDailyStats,
  createDailyTask,
  updateDailyTask,
  changeDailyTaskStatus,
  deleteDailyTask
} from '../api/dailyTask'

const PRIORITY_TEXT = { 1: '核心', 2: '重要', 3: '可选' }

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

const date = ref(todayStr())
const list = ref([])
const stats = ref({ todayStats: {}, currentStreak: 0, history: [] })
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const editingId = ref(null)

const form = reactive({ title: '', estMinutes: 30, priority: 2 })

const today = computed(() => stats.value.todayStats || {})
const rateText = computed(() => `${today.value.completionRate ?? 0}%`)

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
</style>
