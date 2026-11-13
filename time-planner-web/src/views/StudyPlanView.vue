<template>
  <div>
    <h3 class="page-title">学习计划</h3>

    <!-- 列表模式 -->
    <el-card v-if="mode === 'list'">
      <template #header>
        <div class="list-header">
          <span>我的计划</span>
          <div class="list-actions">
            <el-button type="primary" @click="router.push('/plan-chat')">✦ 专属计划制定</el-button>
            <el-button @click="mode = 'create'">表单创建</el-button>
          </div>
        </div>
      </template>
      <div class="list-toolbar">
        <el-select v-model="filterStatus" placeholder="全部状态" clearable size="small" style="width: 140px">
          <el-option label="生成中" value="GENERATING" />
          <el-option label="草稿" value="DRAFT" />
          <el-option label="已确认" value="CONFIRMED" />
          <el-option label="已暂停" value="PAUSED" />
          <el-option label="已完成" value="COMPLETED" />
          <el-option label="生成失败" value="FAILED" />
        </el-select>
        <el-select v-model="sortBy" size="small" style="width: 170px">
          <el-option label="最新创建" value="created_desc" />
          <el-option label="最早创建" value="created_asc" />
          <el-option label="截止日期 近→远" value="deadline_asc" />
          <el-option label="截止日期 远→近" value="deadline_desc" />
        </el-select>
      </div>
      <el-table :data="filteredPlans" v-loading="loading" empty-text="还没有计划，点击右上角创建">
        <el-table-column prop="title" label="目标" min-width="180" />
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag size="small">{{ row.goalType === 'EXAM' ? '应试' : '技能' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="deadline" label="截止日期" width="120" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="生成者" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.generator === 'LLM' ? 'success' : 'info'">
              {{ row.generator === 'LLM' ? 'AI' : '规则' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="380">
          <template #default="{ row }">
            <el-button v-if="row.status === 'GENERATING'" link type="primary" size="small"
                       @click="enterGenerating(row)">查看进度</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="primary" size="small"
                       @click="enterPreview(row.id)">预览 / 编辑</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="success" size="small"
                       @click="enterPreviewAndConfirm(row.id)">确认下发</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="primary" size="small"
                       @click="onCopy(row)">复制</el-button>
            <el-button v-if="['CONFIRMED', 'PAUSED', 'COMPLETED'].includes(row.status)"
                       link type="info" size="small" @click="openProgress(row)">执行情况</el-button>
            <el-button v-if="row.status === 'CONFIRMED'" link type="success" size="small"
                       @click="openReplan(row)">滚动重排</el-button>
            <el-button v-if="row.status === 'CONFIRMED'" link type="warning" size="small"
                       @click="onPause(row)">暂停</el-button>
            <el-button v-if="row.status === 'PAUSED'" link type="success" size="small"
                       @click="onResume(row)">恢复</el-button>
            <el-button v-if="row.status === 'CONFIRMED' || row.status === 'PAUSED'" link type="info" size="small"
                       @click="onComplete(row)">完成</el-button>
            <el-button v-if="row.status === 'FAILED'" link type="warning" size="small"
                       @click="enterGenerating(row)">查看</el-button>
            <el-button v-if="['DRAFT', 'GENERATING', 'FAILED'].includes(row.status)"
                       link type="danger" size="small" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 创建表单 -->
    <GoalFormStep v-else-if="mode === 'create'" @submit="onCreate" @cancel="mode = 'list'" />

    <!-- 生成中（轮询） / 失败卡片 -->
    <GeneratingPanel v-else-if="mode === 'generating'" :plan-id="activePlanId"
                     @done="onGenerated" @retry="mode = 'create'" @back="backToList" />

    <!-- 预览编辑 -->
    <PlanPreviewStep v-else-if="mode === 'preview' && activePlan" :plan="activePlan" :auto-confirm="autoConfirm"
                     @saved="backToList" @back="backToList" @dispatched="onDispatched" />

    <!-- 下发结果 -->
    <DispatchResult v-else-if="mode === 'dispatch' && activePlan && dispatchResult"
                    :plan="activePlan" :result="dispatchResult" @back="backToList" />

    <!-- 执行情况抽屉：不离开列表页，左缘手柄拖拽调宽 + 全屏 -->
    <el-drawer v-model="progressDrawer" class="exec-drawer" :size="drawerSize">
      <template #header>
        <div class="exec-drawer-header">
          <span>执行情况</span>
          <el-button text size="small" @click="toggleFullscreen">{{ isFullscreen ? '还原' : '全屏' }}</el-button>
        </div>
      </template>
      <div class="exec-drawer-grip" title="按住左右拖拽调宽" @pointerdown="onGripDown">⋮</div>
      <PlanProgressCard v-if="progressPlan" :plan="progressPlan"
                        @updated="onProgressUpdated" @replan="openReplan(progressPlan)" />
      <PlanScheduleTimeline v-if="progressPlan" :plan="progressPlan" />
    </el-drawer>

    <!-- 滚动重排抽屉：预览 / 版本历史 -->
    <ReplanDrawer v-model="replanDrawer" :plan="replanPlan" @updated="onReplanUpdated" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { completePlan, copyPlan, createPlan, deletePlan, getPlan, listPlans, pausePlan, resumePlan } from '../api/plan'
import GoalFormStep from './plan/GoalFormStep.vue'
import GeneratingPanel from './plan/GeneratingPanel.vue'
import PlanPreviewStep from './plan/PlanPreviewStep.vue'
import DispatchResult from './plan/DispatchResult.vue'
import PlanProgressCard from './plan/PlanProgressCard.vue'
import PlanScheduleTimeline from './plan/PlanScheduleTimeline.vue'
import ReplanDrawer from './plan/ReplanDrawer.vue'

const mode = ref('list')   // list | create | generating | preview | dispatch
const route = useRoute()
const router = useRouter()
const plans = ref([])
const loading = ref(false)
const activePlanId = ref(null)
const activePlan = ref(null)
const dispatchResult = ref(null)
const autoConfirm = ref(false)
const progressDrawer = ref(false)
const progressPlan = ref(null)
const replanDrawer = ref(false)
const replanPlan = ref(null)

// 执行情况抽屉：手柄拖拽调宽 + 全屏切换，拖拽结果记忆到 localStorage
const drawerSize = ref(localStorage.getItem('planExecDrawerWidth') || '560px')
const isFullscreen = ref(false)
let prevDrawerSize = ''

const toggleFullscreen = () => {
  if (isFullscreen.value) {
    drawerSize.value = prevDrawerSize || '560px'
    isFullscreen.value = false
  } else {
    prevDrawerSize = drawerSize.value
    drawerSize.value = '100%'
    isFullscreen.value = true
  }
}

const onGripDown = e => {
  const grip = e.currentTarget
  const startX = e.clientX
  const startWidth = isFullscreen.value ? window.innerWidth : (parseInt(drawerSize.value) || 560)
  grip.setPointerCapture(e.pointerId)
  const move = ev => {
    const max = Math.floor(window.innerWidth * 0.9)
    const w = Math.min(max, Math.max(360, startWidth + (startX - ev.clientX)))
    isFullscreen.value = false
    drawerSize.value = `${w}px`
  }
  const up = () => {
    grip.removeEventListener('pointermove', move)
    grip.removeEventListener('pointerup', up)
    grip.removeEventListener('pointercancel', up)
    localStorage.setItem('planExecDrawerWidth', drawerSize.value)
  }
  grip.addEventListener('pointermove', move)
  grip.addEventListener('pointerup', up)
  grip.addEventListener('pointercancel', up)
  e.preventDefault()
}

const statusText = s => ({ GENERATING: '生成中', DRAFT: '草稿', CONFIRMED: '已确认', PAUSED: '已暂停', COMPLETED: '已完成', FAILED: '生成失败' }[s] || s)
const statusType = s => ({ GENERATING: 'warning', DRAFT: 'primary', CONFIRMED: 'success', FAILED: 'danger' }[s] || 'info')

// 列表筛选与排序（纯前端，不调后端）
const filterStatus = ref('')
const sortBy = ref('created_desc')
const filteredPlans = computed(() => {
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

const loadList = async () => {
  loading.value = true
  try {
    const res = await listPlans()
    plans.value = res || []
  } finally {
    loading.value = false
  }
}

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
    activePlan.value = res
    autoConfirm.value = true
    mode.value = 'preview'
  } catch { /* 拦截器已提示 */ }
}

/** 执行情况抽屉：查看进度统计，不离开列表 */
const openProgress = row => {
  progressPlan.value = row
  progressDrawer.value = true
}

/** 抽屉内重新排期后：刷新列表并把抽屉绑定的计划换成最新行（PAUSED 可能已推进为 CONFIRMED） */
const onProgressUpdated = async () => {
  const id = progressPlan.value?.id
  await loadList()
  const latest = plans.value.find(p => p.id === id)
  if (latest) {
    progressPlan.value = latest
  }
}

/** 滚动重排抽屉：与执行情况抽屉互斥，避免两层 drawer 叠加 */
const openReplan = row => {
  progressDrawer.value = false
  replanPlan.value = row
  replanDrawer.value = true
}

const onReplanUpdated = async () => {
  await loadList()
  const latest = plans.value.find(p => p.id === replanPlan.value?.id)
  if (latest) {
    replanPlan.value = latest
    progressPlan.value = latest
  }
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
  mode.value = 'list'
  loadList()
}

onMounted(() => {
  loadList()
  // 对话层降级落点：/study-plan?mode=create 直接进表单，省掉用户再点一次
  if (route.query.mode === 'create') {
    mode.value = 'create'
  }
})
</script>

<style scoped>
.list-header { display: flex; justify-content: space-between; align-items: center; }
.list-actions { display: flex; gap: 8px; }
.list-toolbar { display: flex; gap: 12px; margin-bottom: 12px; }
.exec-drawer-header { display: flex; align-items: center; justify-content: space-between; width: 100%; font-size: 16px; font-weight: 600; color: #303133; }
.exec-drawer-grip { position: absolute; left: 0; top: 0; bottom: 0; width: 10px; z-index: 10; display: flex; align-items: center; justify-content: center; cursor: col-resize; touch-action: none; user-select: none; color: #c0c4cc; font-size: 14px; }
.exec-drawer-grip:hover { background: #ecf5ff; color: #409eff; }
:deep(.exec-drawer .el-drawer__header) { margin-bottom: 0; padding-bottom: 12px; }
</style>
