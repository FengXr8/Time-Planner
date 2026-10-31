<template>
  <div>
    <h3 class="page-title">学习计划</h3>

    <!-- 列表模式 -->
    <el-card v-if="mode === 'list'">
      <template #header>
        <div class="list-header">
          <span>我的计划</span>
          <el-button type="primary" @click="mode = 'create'">新建计划</el-button>
        </div>
      </template>
      <el-table :data="plans" v-loading="loading" empty-text="还没有计划，点击右上角创建">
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
        <el-table-column label="操作" width="250">
          <template #default="{ row }">
            <el-button v-if="row.status === 'GENERATING'" link type="primary" size="small"
                       @click="enterGenerating(row)">查看进度</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="primary" size="small"
                       @click="enterPreview(row.id)">预览 / 编辑</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="success" size="small"
                       @click="onConfirm(row)">确认下发</el-button>
            <el-button v-if="row.status === 'CONFIRMED'" link type="warning" size="small"
                       @click="onPause(row)">暂停</el-button>
            <el-button v-if="row.status === 'PAUSED'" link type="success" size="small"
                       @click="onResume(row)">恢复</el-button>
            <el-button v-if="row.status === 'CONFIRMED' || row.status === 'PAUSED'" link type="info" size="small"
                       @click="onComplete(row)">完成</el-button>
            <el-button v-if="row.status === 'FAILED'" link type="warning" size="small"
                       @click="enterGenerating(row)">查看</el-button>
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
    <PlanPreviewStep v-else-if="mode === 'preview' && activePlan" :plan="activePlan"
                     @saved="backToList" @back="backToList" @dispatched="onDispatched" />

    <!-- 下发结果 -->
    <DispatchResult v-else-if="mode === 'dispatch' && activePlan && dispatchResult"
                    :plan="activePlan" :result="dispatchResult" @back="backToList" />
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { completePlan, confirmPlan, createPlan, getPlan, listPlans, pausePlan, resumePlan } from '../api/plan'
import GoalFormStep from './plan/GoalFormStep.vue'
import GeneratingPanel from './plan/GeneratingPanel.vue'
import PlanPreviewStep from './plan/PlanPreviewStep.vue'
import DispatchResult from './plan/DispatchResult.vue'

const mode = ref('list')   // list | create | generating | preview | dispatch
const plans = ref([])
const loading = ref(false)
const activePlanId = ref(null)
const activePlan = ref(null)
const dispatchResult = ref(null)

const statusText = s => ({ GENERATING: '生成中', DRAFT: '草稿', CONFIRMED: '已确认', PAUSED: '已暂停', COMPLETED: '已完成', FAILED: '生成失败' }[s] || s)
const statusType = s => ({ GENERATING: 'warning', DRAFT: 'primary', CONFIRMED: 'success', FAILED: 'danger' }[s] || 'info')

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
  mode.value = 'preview'
}

/** 预览页确认下发成功：直接进入结果页 */
const onDispatched = ({ plan, result }) => {
  activePlan.value = plan
  dispatchResult.value = result
  mode.value = 'dispatch'
}

const onConfirm = async row => {
  try {
    await ElMessageBox.confirm(
      `确认下发「${row.title}」？下发后将生成每日清单与复习任务，截止日前装不下的任务会标记为延期。`,
      '确认下发',
      { type: 'warning', confirmButtonText: '确认下发', cancelButtonText: '再想想' }
    )
  } catch {
    return
  }
  try {
    const result = await confirmPlan(row.id)
    const plan = await getPlan(row.id)
    activePlan.value = plan
    dispatchResult.value = result
    mode.value = 'dispatch'
    ElMessage.success(`已下发 ${result.dispensedCount} 条任务`)
  } catch { /* 拦截器已提示 */ }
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

const enterGenerating = row => {
  activePlanId.value = row.id
  mode.value = 'generating'
}

const enterPreview = async id => {
  try {
    const res = await getPlan(id)
    activePlan.value = res
    mode.value = 'preview'
  } catch { /* 拦截器已提示 */ }
}

const backToList = () => {
  activePlanId.value = null
  activePlan.value = null
  dispatchResult.value = null
  mode.value = 'list'
  loadList()
}

onMounted(loadList)
</script>

<style scoped>
.list-header { display: flex; justify-content: space-between; align-items: center; }
</style>
