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
          <el-tag size="small">{{ plan.goalType === 'EXAM' ? '应试' : '技能' }}</el-tag>
        </div>
      </template>

      <!-- 计划参数：截止日期与每周投入可就地修改，保存后重新预览 -->
      <div class="meta-edit">
        <span class="meta-label">截止日期</span>
        <el-date-picker v-model="meta.deadline" type="date" value-format="YYYY-MM-DD" size="small"
                        :disabled-date="isPastDate" style="width: 150px" />
        <span class="meta-label">每周可投入</span>
        <el-input-number v-model="meta.weeklyHours" :min="0.5" :max="70" :step="0.5" size="small"
                         controls-position="right" style="width: 120px" />
        <span class="unit">小时</span>
        <span class="meta-label">周末投入</span>
        <el-input-number v-model="meta.weekendHours" :min="0" :max="meta.weeklyHours" :step="0.5" size="small"
                         :controls="false" style="width: 100px" />
        <span class="unit">小时</span>
        <el-button size="small" type="primary" plain :loading="savingMeta" @click="saveMeta">保存参数</el-button>
      </div>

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
            <el-table-column label="任务标题" min-width="180">
              <template #default="{ row }">
                <el-input v-model="row.title" size="small" maxlength="200" />
              </template>
            </el-table-column>
            <el-table-column label="完成标准" min-width="200">
              <template #default="{ row }">
                <el-input v-model="row.completionCriteria" size="small" maxlength="500"
                          placeholder="做完哪些题/产出什么/通过什么自测（可选）" />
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
            <el-table-column label="任务类型" width="120">
              <template #default="{ row }">
                <el-select v-model="row.taskType" size="small" placeholder="未标注" clearable>
                  <el-option label="输入" value="INPUT" />
                  <el-option label="做题" value="PRACTICE" />
                  <el-option label="背诵" value="RECITE" />
                  <el-option label="输出" value="OUTPUT" />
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
          <div class="start-from">
            <span>起始日：</span>
            <el-radio-group v-model="startFrom" size="small" @change="refreshPreview">
              <el-radio-button value="TOMORROW">明天</el-radio-button>
              <el-radio-button value="TODAY">今天</el-radio-button>
            </el-radio-group>
          </div>

          <el-alert v-if="preview.overDeadline" type="error" show-icon :closable="false"
                    :title="`任务总时长超过截止日前的总容量（每日约 ${preview.capPerDay} 分钟），部分任务将延期`"
                    style="margin-bottom: 8px" />
          <el-alert v-if="preview.capacityWarning" type="warning" show-icon :closable="false"
                    :title="preview.capacityWarning" style="margin-bottom: 8px" />
          <el-alert v-if="capBelowMin" type="error" show-icon :closable="false" style="margin-bottom: 8px"
                    title="日均容量低于单任务时长（30 分钟），部分任务将独占一天。建议提高每周投入或延长截止日期。" />

          <div class="preview-summary">
            <span>{{ capacityText }}</span>
            <span>预计延期 <b class="warn">{{ preview.predictedDelayedCount }}</b> 条</span>
            <span>空日独占 <b>{{ preview.predictedSoloCount }}</b> 条</span>
          </div>

          <!-- 可行性检查：总需 vs 总可用 -->
          <div class="feasibility">
            <div class="feas-row">
              <span>任务总需时长</span>
              <b>{{ fmtMin(preview.totalNeededMinutes) }}</b>
            </div>
            <div class="feas-row">
              <span>截止日前总可用</span>
              <b :class="{ 'over': preview.totalNeededMinutes > preview.totalAvailableMinutes }">
                {{ fmtMin(preview.totalAvailableMinutes) }}
              </b>
            </div>
            <div class="feas-row">
              <span>周中单日容量 / 周末单日容量</span>
              <b>{{ preview.weekdayCapMinutes }} / {{ preview.weekendCapMinutes }} 分钟</b>
            </div>
            <div v-if="preview.totalNeededMinutes > preview.totalAvailableMinutes" class="feas-gap">
              <el-tag type="danger">缺口 {{ fmtMin(preview.totalNeededMinutes - preview.totalAvailableMinutes) }}</el-tag>
              <span>任务总时长超过可用容量，必然有任务延期。建议减少任务范围、增加每周投入或延长截止日期。</span>
            </div>
          </div>

          <!-- 逐周冲突 -->
          <div v-if="weekConflictCount > 0" class="week-conflicts">
            <div class="conflict-title">
              <el-tag type="warning">逐周冲突（{{ weekConflictCount }} 周超容）</el-tag>
            </div>
            <div v-for="w in preview.weekConflicts.filter(x => x.overCap)" :key="w.weekIndex" class="conflict-item">
              第 {{ w.weekIndex }} 周（{{ w.startDate }} ~ {{ w.endDate }}）：
              安排 <b>{{ fmtMin(w.loadMinutes) }}</b>，容量 {{ fmtMin(w.capMinutes) }}，
              <span class="over">超 {{ fmtMin(w.overMinutes) }}</span>
            </div>
          </div>

          <div v-if="capBelowMin" class="adjust-row">
            <el-button size="small" type="warning" plain @click="goAdjust">去调整参数</el-button>
          </div>
          <LoadHeatBar :days="preview.days" />
        </template>
      </div>
      <template #footer>
        <div class="dialog-footer">
          <span class="confirm-tip">确认后开始排程，任务内容仍可在待办页调整</span>
          <div>
            <el-button @click="previewDialog = false">再想想</el-button>
            <el-button type="primary" :loading="dispatching" :disabled="previewLoading || !preview" @click="doConfirm">确认下发</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmPlan, getDispatchPreview, updatePlanTree } from '../../api/plan'
import LoadHeatBar from './LoadHeatBar.vue'

const props = defineProps({
  plan: { type: Object, required: true },
  /** 从列表「确认下发」进入时自动打开预览弹窗 */
  autoConfirm: { type: Boolean, default: false }
})
const emit = defineEmits(['saved', 'back', 'dispatched'])

const activeNames = ref([0])
const saving = ref(false)
const savingMeta = ref(false)
const dispatching = ref(false)
const previewDialog = ref(false)
const previewLoading = ref(false)
const preview = ref(null)
const startFrom = ref('TOMORROW')

// 计划参数：可编辑，保存时随任务树一起提交
const meta = reactive({
  deadline: props.plan.deadline || '',
  weeklyHours: Number(props.plan.weeklyHours ?? 10),
  weekendHours: props.plan.weekendHours != null ? Number(props.plan.weekendHours) : null
})

// 深拷贝为可编辑草稿，不直接改 props
const draft = reactive({
  phases: (props.plan.phases || []).map(p => ({
    name: p.name,
    goal: p.goal,
    tasks: p.tasks.map(t => ({
      subject: t.subject, title: t.title,
      completionCriteria: t.completionCriteria || '',
      estMinutes: t.estMinutes, priority: t.priority,
      // v2：任务类型随树保存，编辑时不能丢（后端 task_type 列，null=未标注）
      taskType: t.taskType || null
    }))
  }))
})

const phaseSum = phase => phase.tasks.reduce((s, t) => s + (t.estMinutes || 0), 0)

const isPastDate = d => {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return d.getTime() <= today.getTime()
}

const capBelowMin = computed(() => !!preview.value && preview.value.capPerDay < 30)

const weekConflictCount = computed(() =>
  preview.value ? preview.value.weekConflicts.filter(w => w.overCap).length : 0)

const capacityText = computed(() => {
  if (!preview.value) return ''
  return `每周 ${meta.weeklyHours}h → 日均约 ${preview.value.capPerDay} 分钟（新学预算 ${preview.value.budgetPerDay} 分钟）`
})

const fmtMin = m => {
  if (m == null) return '-'
  const h = Math.floor(m / 60)
  const min = m % 60
  return h > 0 ? `${h}h${min > 0 ? min + 'm' : ''}` : `${min}m`
}

const addTask = phase => {
  phase.tasks.push({
    subject: props.plan.subjects?.[0] || '', title: '', completionCriteria: '', estMinutes: 60, priority: 2,
    taskType: null
  })
}

const addPhase = () => {
  draft.phases.push({
    name: `第 ${draft.phases.length + 1} 阶段`, goal: '',
    tasks: [{
      subject: props.plan.subjects?.[0] || '', title: '', completionCriteria: '', estMinutes: 60, priority: 2,
      taskType: null
    }]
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

const validateMeta = () => {
  if (!meta.deadline) {
    ElMessage.warning('请填写截止日期')
    return false
  }
  return true
}

const buildPayload = () => ({
  phases: draft.phases,
  deadline: meta.deadline,
  weeklyHours: meta.weeklyHours,
  weekendHours: meta.weekendHours
})

const save = async () => {
  if (!validateDraft()) return
  saving.value = true
  try {
    await updatePlanTree(props.plan.id, buildPayload())
    ElMessage.success('已保存')
    emit('saved')
  } finally {
    saving.value = false
  }
}

/** 仅保存计划参数（不离开页面），对话框打开时同步刷新预览 */
const saveMeta = async () => {
  if (!validateDraft() || !validateMeta()) return
  savingMeta.value = true
  try {
    const updated = await updatePlanTree(props.plan.id, buildPayload())
    meta.deadline = updated.deadline
    meta.weeklyHours = Number(updated.weeklyHours ?? meta.weeklyHours)
    meta.weekendHours = updated.weekendHours != null ? Number(updated.weekendHours) : meta.weekendHours
    ElMessage.success('计划参数已保存')
    if (previewDialog.value) {
      await fetchPreview()
    }
  } finally {
    savingMeta.value = false
  }
}

/** 拉取预览（dry-run），startFrom 决定首日 */
const fetchPreview = async () => {
  previewLoading.value = true
  try {
    preview.value = await getDispatchPreview(props.plan.id, startFrom.value)
  } catch {
    previewDialog.value = false
  } finally {
    previewLoading.value = false
  }
}

/** 切换起始日：清空旧数据后重算 */
const refreshPreview = async () => {
  preview.value = null
  await fetchPreview()
}

/** 确认并下发第一步：先保存编辑内容与参数，再拉取下发热力预览 */
const openPreview = async () => {
  if (!validateDraft() || !validateMeta()) return
  preview.value = null
  previewDialog.value = true
  try {
    await updatePlanTree(props.plan.id, buildPayload())
    await fetchPreview()
  } catch {
    previewDialog.value = false
  }
}

/** 容量过低时收起弹窗，引导用户修改上方参数 */
const goAdjust = () => {
  previewDialog.value = false
  ElMessage.info('请在上方「计划参数」调整截止日期或每周可投入，保存后再次预览')
}

/** 二次确认：任务树与参数已在 openPreview 保存，直接按所选起始日下发 */
const doConfirm = async () => {
  dispatching.value = true
  try {
    const result = await confirmPlan(props.plan.id, startFrom.value)
    previewDialog.value = false
    ElMessage.success(`已下发 ${result.dispensedCount} 条任务`)
    emit('dispatched', {
      plan: { ...props.plan, deadline: meta.deadline, weeklyHours: meta.weeklyHours },
      result
    })
  } catch {
    /* 拦截器已提示 */
  } finally {
    dispatching.value = false
  }
}

onMounted(() => {
  if (props.autoConfirm) {
    openPreview()
  }
})
</script>

<style scoped>
.header { display: flex; justify-content: space-between; align-items: center; }
.meta-edit {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  margin-bottom: 12px;
  border-radius: 6px;
  background: #f5f7fa;
  font-size: 13px;
  color: #606266;
}
.meta-label { color: #909399; }
.unit { color: #909399; }
.phase-title { display: flex; align-items: center; gap: 12px; width: 100%; }
.phase-goal { color: #909399; font-size: 13px; flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.phase-sum { color: #606266; font-size: 13px; margin-right: 12px; }
.phase-actions { margin-top: 8px; }
.footer { display: flex; justify-content: space-between; margin-top: 16px; }
.dialog-footer { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.dialog-footer .confirm-tip { font-size: 12px; color: #64748b; }
.start-from { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; font-size: 13px; color: #606266; }
.preview-summary { display: flex; flex-wrap: wrap; gap: 18px; font-size: 13px; color: #606266; margin-bottom: 10px; }
.preview-summary .warn { color: #e6a23c; }
.adjust-row { margin-bottom: 10px; }
.feasibility {
  background: #fafafa;
  border-radius: 6px;
  padding: 10px 12px;
  margin-bottom: 10px;
  font-size: 13px;
}
.feas-row { display: flex; justify-content: space-between; padding: 3px 0; color: #606266; }
.feas-row b { color: #303133; }
.feas-row b.over { color: #f56c6c; }
.feas-gap { display: flex; align-items: center; gap: 8px; margin-top: 8px; color: #f56c6c; font-size: 12px; }
.week-conflicts { margin-bottom: 10px; font-size: 13px; }
.conflict-title { margin-bottom: 6px; }
.conflict-item { padding: 3px 0; color: #606266; }
.conflict-item .over { color: #f56c6c; font-weight: 600; }
</style>
