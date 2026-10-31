<template>
  <div class="plan-preview">
    <!-- 降级横幅：generator=RULE 时标记；llmEnabled=true 表示在线降级(警告)，false 表示主动离线(中性) -->
    <el-alert v-if="plan.generator === 'RULE'" :type="plan.llmEnabled ? 'warning' : 'info'" show-icon :closable="false"
              :title="plan.llmEnabled ? '本计划由离线规则模板生成（AI 已降级），请逐条核对后再保存' : '当前为离线规则模式（AI 未启用）'"
              style="margin-bottom: 12px" />

    <el-card>
      <template #header>
        <div class="header">
          <span>{{ plan.title }}</span>
          <div>
            <el-tag size="small" style="margin-right: 8px">{{ plan.goalType === 'EXAM' ? '应试' : '技能' }}</el-tag>
            <el-tag size="small" type="info">截止 {{ plan.deadline }}</el-tag>
            <el-tag size="small" type="info" style="margin-left: 8px">每周 {{ plan.weeklyHours }}h</el-tag>
          </div>
        </div>
      </template>

      <el-collapse v-model="activeNames">
        <el-collapse-item v-for="(phase, pi) in draft.phases" :key="pi" :name="pi">
          <template #title>
            <div class="phase-title">
              <b>第 {{ pi + 1 }} 阶段 · {{ phase.name }}</b>
              <span class="phase-goal">{{ phase.goal }}</span>
              <span class="phase-sum">{{ phase.tasks.length }} 任务 / {{ phaseSum(phase) }} 分钟</span>
            </div>
          </template>

          <el-table :data="phase.tasks" size="small">
            <el-table-column label="科目" width="140">
              <template #default="{ row }">
                <el-input v-model="row.subject" size="small" maxlength="50" />
              </template>
            </el-table-column>
            <el-table-column label="任务标题">
              <template #default="{ row }">
                <el-input v-model="row.title" size="small" maxlength="200" />
              </template>
            </el-table-column>
            <el-table-column label="时长(分钟)" width="150">
              <template #default="{ row }">
                <el-input-number v-model="row.estMinutes" size="small" :min="30" :max="180" :step="5" />
              </template>
            </el-table-column>
            <el-table-column label="优先级" width="120">
              <template #default="{ row }">
                <el-select v-model="row.priority" size="small">
                  <el-option label="1 核心" :value="1" />
                  <el-option label="2 重要" :value="2" />
                  <el-option label="3 可选" :value="3" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column width="70">
              <template #default="{ $index }">
                <el-button link type="danger" size="small"
                           @click="phase.tasks.splice($index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="phase-actions">
            <el-button size="small" @click="addTask(phase)">+ 添加任务</el-button>
            <el-button size="small" type="danger" plain @click="removePhase(pi)">删除阶段</el-button>
          </div>
        </el-collapse-item>
      </el-collapse>

      <div class="footer">
        <el-button size="small" @click="addPhase">+ 添加阶段</el-button>
        <div>
          <el-button @click="$emit('back')">返回列表</el-button>
          <el-button type="primary" plain :loading="saving" @click="save">保存修改</el-button>
          <el-button type="primary" :loading="dispatching" @click="openPreview">确认并下发</el-button>
        </div>
      </div>
    </el-card>

    <!-- 下发预览：先看负荷与延期风险，再二次确认 -->
    <el-dialog v-model="previewDialog" title="下发预览" width="640px">
      <div v-loading="previewLoading" style="min-height: 120px">
        <template v-if="preview">
          <el-alert v-if="preview.overDeadline" type="error" show-icon :closable="false"
                    :title="`任务总时长超过截止日前的总容量（每日约 ${preview.capPerDay} 分钟），部分任务将延期`"
                    style="margin-bottom: 8px" />
          <el-alert v-if="preview.capacityWarning" type="warning" show-icon :closable="false"
                    :title="preview.capacityWarning" style="margin-bottom: 8px" />
          <div class="preview-summary">
            <span>每日容量 <b>{{ preview.capPerDay }}</b> 分钟（新学预算 {{ preview.budgetPerDay }} 分钟）</span>
            <span>预计延期 <b class="warn">{{ preview.predictedDelayedCount }}</b> 条</span>
            <span>空日独占 <b>{{ preview.predictedSoloCount }}</b> 条</span>
          </div>
          <LoadHeatBar :days="preview.days" />
        </template>
      </div>
      <template #footer>
        <el-button @click="previewDialog = false">再想想</el-button>
        <el-button type="primary" :loading="dispatching" :disabled="previewLoading" @click="doConfirm">确认下发</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmPlan, getDispatchPreview, updatePlanTree } from '../../api/plan'
import LoadHeatBar from './LoadHeatBar.vue'

const props = defineProps({ plan: { type: Object, required: true } })
const emit = defineEmits(['saved', 'back', 'dispatched'])

const activeNames = ref([0])
const saving = ref(false)
const dispatching = ref(false)
const previewDialog = ref(false)
const previewLoading = ref(false)
const preview = ref(null)
// 深拷贝为可编辑草稿，不直接改 props
const draft = reactive({
  phases: (props.plan.phases || []).map(p => ({
    name: p.name,
    goal: p.goal,
    tasks: p.tasks.map(t => ({
      subject: t.subject, title: t.title, estMinutes: t.estMinutes, priority: t.priority
    }))
  }))
})

const phaseSum = phase => phase.tasks.reduce((s, t) => s + (t.estMinutes || 0), 0)

const addTask = phase => {
  phase.tasks.push({
    subject: props.plan.subjects?.[0] || '', title: '', estMinutes: 60, priority: 2
  })
}

const addPhase = () => {
  draft.phases.push({
    name: `第 ${draft.phases.length + 1} 阶段`, goal: '',
    tasks: [{ subject: props.plan.subjects?.[0] || '', title: '', estMinutes: 60, priority: 2 }]
  })
  activeNames.value.push(draft.phases.length - 1)
}

const removePhase = pi => {
  if (draft.phases.length <= 1) {
    ElMessage.warning('计划至少保留 1 个阶段')
    return
  }
  draft.phases.splice(pi, 1)
}

/** 前端先拦一道空标题/空阶段（后端仍有硬校验） */
const validateDraft = () => {
  for (const p of draft.phases) {
    for (const t of p.tasks) {
      if (!t.title || !t.title.trim()) {
        ElMessage.warning('存在空标题任务，请补全或删除')
        return false
      }
    }
    if (p.tasks.length === 0) {
      ElMessage.warning('每个阶段至少保留 1 个任务')
      return false
    }
  }
  return true
}

const save = async () => {
  if (!validateDraft()) return
  saving.value = true
  try {
    await updatePlanTree(props.plan.id, { phases: draft.phases })
    ElMessage.success('已保存')
    emit('saved')
  } finally {
    saving.value = false
  }
}

/** 确认并下发第一步：先保存编辑内容，再拉取下发热力预览 */
const openPreview = async () => {
  if (!validateDraft()) return
  preview.value = null
  previewDialog.value = true
  previewLoading.value = true
  try {
    await updatePlanTree(props.plan.id, { phases: draft.phases })
    preview.value = await getDispatchPreview(props.plan.id)
  } catch {
    previewDialog.value = false
  } finally {
    previewLoading.value = false
  }
}

/** 二次确认：生成每日清单与复习任务，进入结果页 */
const doConfirm = async () => {
  dispatching.value = true
  try {
    const plan = await updatePlanTree(props.plan.id, { phases: draft.phases })
    const result = await confirmPlan(props.plan.id)
    previewDialog.value = false
    ElMessage.success(`已下发 ${result.dispensedCount} 条任务`)
    emit('dispatched', { plan, result })
  } catch {
    /* 拦截器已提示 */
  } finally {
    dispatching.value = false
  }
}
</script>

<style scoped>
.header { display: flex; justify-content: space-between; align-items: center; }
.phase-title { display: flex; align-items: center; gap: 12px; width: 100%; }
.phase-goal { color: #909399; font-size: 13px; flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.phase-sum { color: #606266; font-size: 13px; margin-right: 12px; }
.phase-actions { margin-top: 8px; }
.footer { display: flex; justify-content: space-between; margin-top: 16px; }
.preview-summary { display: flex; gap: 18px; font-size: 13px; color: #606266; margin-bottom: 10px; }
.preview-summary .warn { color: #e6a23c; }
</style>
