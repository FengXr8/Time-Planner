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
        <el-table-column label="操作" width="160">
          <template #default="{ row }">
            <el-button v-if="row.status === 'GENERATING'" link type="primary" size="small"
                       @click="enterGenerating(row)">查看进度</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="primary" size="small"
                       @click="enterPreview(row.id)">预览 / 编辑</el-button>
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
                     @saved="backToList" @back="backToList" />
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { createPlan, getPlan, listPlans } from '../api/plan'
import GoalFormStep from './plan/GoalFormStep.vue'
import GeneratingPanel from './plan/GeneratingPanel.vue'
import PlanPreviewStep from './plan/PlanPreviewStep.vue'

const mode = ref('list')   // list | create | generating | preview
const plans = ref([])
const loading = ref(false)
const activePlanId = ref(null)
const activePlan = ref(null)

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
  mode.value = 'list'
  loadList()
}

onMounted(loadList)
</script>

<style scoped>
.list-header { display: flex; justify-content: space-between; align-items: center; }
</style>
