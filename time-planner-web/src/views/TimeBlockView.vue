<template>
  <div>
    <h3 class="page-title">时间记录</h3>

    <!-- 日期切换 + 当日概览 + 入口 -->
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
          <span>已记录 <b>{{ fmtMinutes(summary.totalMinutes) }}</b></span>
          <el-divider direction="vertical" />
          <span>未记录 <b>{{ fmtMinutes(summary.unrecordedMinutes) }}</b></span>
          <el-divider direction="vertical" />
          <span>{{ summary.blockCount || 0 }} 条</span>
        </div>
        <div class="spacer" />
        <el-button @click="catDrawer = true">分类管理</el-button>
        <el-button type="primary" @click="openCreate">快速录入</el-button>
      </div>
    </el-card>

    <!-- 单日时间轴 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <template #header>
        <div class="axis-header">
          <span>时间轴</span>
          <span class="axis-tip">点击空白处快速录入，点击色块编辑</span>
        </div>
      </template>
      <RingAxis :date="date" :blocks="list" @pick-slot="onPickSlot" @edit-block="openEdit" />
    </el-card>

    <!-- 当日列表 -->
    <el-card shadow="never">
      <el-table v-loading="loading" :data="list" style="width: 100%">
        <el-table-column label="时间段" width="190">
          <template #default="{ row }">
            {{ fmtTime(row.startTime) }} ~ {{ fmtTime(row.endTime) }}
            <el-tag v-if="isCrossDay(row)" size="small" type="warning">跨天</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="时长" width="110">
          <template #default="{ row }">{{ fmtMinutes(row.durationMinutes) }}</template>
        </el-table-column>
        <el-table-column label="分类" width="120">
          <template #default="{ row }">
            <el-tag
              size="small"
              :style="{ background: row.categoryColor, borderColor: row.categoryColor, color: '#fff' }"
            >
              {{ row.categoryName }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="备注" />
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>这一天还没有记录，点右上角「快速录入」开始</template>
      </el-table>
    </el-card>

    <!-- 录入 / 编辑 -->
    <el-dialog v-model="dialog" :title="editingId ? '编辑记录' : '快速录入'" width="440px">
      <el-form label-width="72px">
        <el-form-item label="分类">
          <el-select v-model="form.categoryId" style="width: 100%" placeholder="选择分类">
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
          <div v-if="crossDay" style="font-size: 12px; color: #E6A23C; line-height: 1.6">
            结束早于开始，将记为次日；跨天部分由后端自动拆分成两条
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" maxlength="50" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 分类管理 -->
    <el-drawer v-model="catDrawer" title="分类管理" size="380px">
      <div v-for="c in categories" :key="c.id" class="cat-row">
        <el-color-picker v-model="c.color" size="small" @change="v => saveCategory(c, v)" />
        <span class="cat-name">{{ c.name }}</span>
        <el-button link type="danger" size="small" @click="removeCategory(c)">删除</el-button>
      </div>
      <el-divider />
      <div class="cat-add">
        <el-input v-model="newCategory.name" placeholder="新分类名称" style="flex: 1" />
        <el-color-picker v-model="newCategory.color" size="small" />
        <el-button type="primary" @click="addCategory">添加</el-button>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listTimeBlocks,
  getSummary,
  createTimeBlock,
  updateTimeBlock,
  deleteTimeBlock
} from '../api/timeBlock'
import { listCategories, createCategory, updateCategory, deleteCategory } from '../api/category'
import RingAxis from '../components/RingAxis.vue'

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

const date = ref(todayStr())
const list = ref([])
const summary = ref({})
const categories = ref([])
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const catDrawer = ref(false)
const editingId = ref(null)

const form = reactive({ categoryId: null, startTime: '', endTime: '', note: '' })
const newCategory = reactive({ name: '', color: '#409EFF' })

const crossDay = computed(() => !!form.startTime && !!form.endTime && form.endTime <= form.startTime)

function fmtTime(v) {
  return String(v || '').replace('T', ' ').substring(11, 16)
}

function fmtMinutes(m) {
  if (m === null || m === undefined) return '0 分钟'
  const h = Math.floor(m / 60)
  const mm = m % 60
  return h > 0 ? `${h} 小时 ${mm} 分` : `${mm} 分钟`
}

function isCrossDay(row) {
  return String(row.endTime || '').substring(0, 10) !== String(row.startTime || '').substring(0, 10)
}

function nextDay(d) {
  const dt = new Date(d)
  dt.setDate(dt.getDate() + 1)
  return `${dt.getFullYear()}-${pad(dt.getMonth() + 1)}-${pad(dt.getDate())}`
}

async function loadCategories() {
  categories.value = await listCategories()
}

async function reload() {
  loading.value = true
  try {
    const [blocks, sum] = await Promise.all([listTimeBlocks(date.value), getSummary(date.value)])
    list.value = blocks
    summary.value = sum
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.categoryId = categories.value.length ? categories.value[0].id : null
  form.startTime = ''
  form.endTime = ''
  form.note = ''
  dialog.value = true
}

function openEdit(row) {
  editingId.value = row.id
  form.categoryId = row.categoryId
  form.startTime = fmtTime(row.startTime)
  form.endTime = fmtTime(row.endTime)
  form.note = row.note || ''
  dialog.value = true
}

/** 时间轴空白处点击：带入起止时间，直接进入新增 */
function onPickSlot({ start, end }) {
  editingId.value = null
  form.categoryId = categories.value.length ? categories.value[0].id : null
  form.startTime = start
  form.endTime = end
  form.note = ''
  dialog.value = true
}

async function submit() {
  if (!form.categoryId || !form.startTime || !form.endTime) {
    ElMessage.warning('请填写分类与时间')
    return
  }
  // 后端 @JsonFormat 要求 yyyy-MM-dd HH:mm（不带秒），多拼 ":00" 会反序列化失败
  const startTime = `${date.value} ${form.startTime}`
  const endTime = `${crossDay.value ? nextDay(date.value) : date.value} ${form.endTime}`
  const payload = { categoryId: form.categoryId, startTime, endTime, note: form.note }

  saving.value = true
  try {
    if (editingId.value) {
      await updateTimeBlock(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      const created = await createTimeBlock(payload)
      ElMessage.success(created.length > 1 ? `已记录，跨天拆分为 ${created.length} 条` : '已记录')
    }
    dialog.value = false
    await reload()
  } finally {
    saving.value = false
  }
}

async function onDelete(row) {
  await ElMessageBox.confirm(`删除 ${fmtTime(row.startTime)}~${fmtTime(row.endTime)} 的记录？`, '确认', {
    type: 'warning'
  })
  await deleteTimeBlock(row.id)
  ElMessage.success('已删除')
  await reload()
}

async function addCategory() {
  if (!newCategory.name.trim()) {
    ElMessage.warning('请输入分类名称')
    return
  }
  await createCategory({ name: newCategory.name.trim(), color: newCategory.color, sort: 99 })
  newCategory.name = ''
  ElMessage.success('已添加')
  await loadCategories()
}

async function saveCategory(c, color) {
  await updateCategory(c.id, { name: c.name, color, sort: c.sort })
  ElMessage.success('已保存')
}

async function removeCategory(c) {
  await ElMessageBox.confirm(`删除分类「${c.name}」？`, '确认', { type: 'warning' })
  await deleteCategory(c.id)
  ElMessage.success('已删除')
  await loadCategories()
}

onMounted(async () => {
  await loadCategories()
  await reload()
})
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
.axis-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.axis-tip {
  font-size: 12px;
  color: #909399;
}
.spacer {
  flex: 1;
}
.cat-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
  border-bottom: 1px solid #f2f2f2;
}
.cat-name {
  flex: 1;
}
.cat-add {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
