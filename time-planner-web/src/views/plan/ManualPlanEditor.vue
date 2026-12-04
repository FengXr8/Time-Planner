<template>
  <div class="mpe-page" v-loading="loading">
    <header class="mpe-head">
      <div class="mpe-head-main">
        <h2>{{ localId ? '编辑手动清单计划' : '手动清单计划' }}</h2>
        <p>自己定阶段、列任务；确认后不会预先排期，做到哪项就打卡哪项。</p>
      </div>
      <span v-if="localId" class="mpe-draft-tag">草稿已保存 · #{{ localId }}</span>
    </header>

    <!-- 目标信息 -->
    <section class="sg-card mpe-meta">
      <div class="mpe-field mpe-field-title">
        <label>目标标题 <i>*</i></label>
        <el-input v-model="form.title" maxlength="100" placeholder="如：2027 考研英语一" />
      </div>
      <div class="mpe-field">
        <label>考试 / 截止日期 <i>*</i></label>
        <el-date-picker
          v-model="form.deadline"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="选择日期"
          class="mpe-date"
        />
      </div>
      <div class="mpe-field">
        <label>目标类型</label>
        <el-select v-model="form.goalType" class="mpe-select">
          <el-option label="应试备考" value="EXAM" />
          <el-option label="技能练习" value="SKILL" />
        </el-select>
      </div>
    </section>

    <!-- 阶段区 -->
    <section v-for="(phase, pi) in form.phases" :key="phase.key" class="sg-card mpe-phase">
      <header class="mpe-phase-head">
        <span class="mpe-phase-index">{{ pi + 1 }}</span>
        <el-input v-model="phase.name" maxlength="100" placeholder="如：基础巩固期" class="mpe-phase-name" />
        <span class="mpe-phase-sum">{{ phase.tasks.length }} 项 · {{ phaseMinutes(phase) }} 分钟</span>
        <button class="mpe-text-del" type="button" @click="removePhase(pi)">删除阶段</button>
      </header>
      <el-input
        v-model="phase.goal"
        maxlength="500"
        placeholder="阶段目标（选填），如：打牢词汇与长难句基础"
        class="mpe-phase-goal"
      />

      <div class="mpe-tasks">
        <div v-for="(task, ti) in phase.tasks" :key="task.key" class="mpe-task" :class="{ done: task.status === 'DONE' }">
          <div class="mpe-task-main">
            <span class="mpe-task-dot" :class="{ done: task.status === 'DONE' }">
              <SgIcon v-if="task.status === 'DONE'" name="check" :size="11" />
            </span>
            <el-input
              v-model="task.title"
              maxlength="200"
              class="mpe-task-title"
              placeholder="任务标题（必填），如：高数·第一章极限 精讲+课后习题"
            />
            <span class="mpe-min-wrap">
              <el-input-number
                v-model="task.estMinutes"
                :min="1"
                :max="480"
                :step="10"
                controls-position="right"
                class="mpe-min"
              />
              <span class="mpe-min-unit">分钟</span>
            </span>
            <div class="mpe-task-ops">
              <button class="mpe-link" type="button" @click="task.more = !task.more">
                {{ task.more ? '收起' : '更多' }}
              </button>
              <button
                class="mpe-link danger"
                type="button"
                :disabled="task.status === 'DONE'"
                :title="task.status === 'DONE' ? '已打卡任务不可删除' : '删除任务'"
                @click="removeTask(phase, ti)"
              >删除</button>
            </div>
          </div>

          <div v-if="task.more" class="mpe-task-extra">
            <el-input v-model="task.subject" maxlength="50" placeholder="科目（选填），如：高数" />
            <el-input v-model="task.completionCriteria" maxlength="500" placeholder="完成标准（选填），如：正确率 ≥ 70%" />
            <el-select v-model="task.priority" class="mpe-priority">
              <el-option label="1 核心" :value="1" />
              <el-option label="2 重要" :value="2" />
              <el-option label="3 可选" :value="3" />
            </el-select>
          </div>

          <p v-if="task.status === 'DONE'" class="mpe-task-done-tip">
            已打卡{{ task.completedAt ? '（' + fmtCompleted(task.completedAt) + '）' : '' }}，不可删除或改期
          </p>
        </div>

        <div v-if="!phase.tasks.length" class="mpe-task-empty">还没有任务，点下面按钮添加第一条</div>
      </div>

      <div class="mpe-phase-actions">
        <button class="sg-btn ghost mpe-add-task" type="button" @click="addTask(phase)">
          <SgIcon name="plus" :size="14" /> 添加任务
        </button>
      </div>
    </section>

    <button class="mpe-add-phase" type="button" @click="addPhase">
      <SgIcon name="plus" :size="15" /> 添加阶段
    </button>

    <!-- 底部操作 -->
    <div class="mpe-footer">
      <button class="sg-btn ghost" type="button" @click="emit('cancel')">返回学习计划</button>
      <div class="mpe-footer-right">
        <button class="sg-btn ghost" type="button" :disabled="savingDraft || confirming" @click="saveDraft">
          {{ savingDraft ? '保存中…' : '保存草稿' }}
        </button>
        <button class="sg-btn" type="button" :disabled="savingDraft || confirming" @click="confirmPlan">
          {{ confirming ? '确认中…' : '确认目标计划' }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmManualPlan, createManualPlan, getPlan, updateManualTree } from '../../api/plan'
import SgIcon from '../../components/sg/SgIcon.vue'

const props = defineProps({
  /** 有值=编辑已存在的 DRAFT / CONFIRMED 计划，从 getPlan 回填 */
  planId: { type: [Number, String], default: null }
})
const emit = defineEmits(['saved', 'confirmed', 'cancel'])

let uid = 0
const nextKey = () => ++uid

const localId = ref(props.planId || null)
const loading = ref(false)
const savingDraft = ref(false)
const confirming = ref(false)

const form = reactive({
  title: '',
  deadline: '',
  goalType: 'EXAM',
  phases: []
})
// 删除只走后端 removePhaseIds / removeTaskIds（增量同步，不整树覆盖）
const removePhaseIds = ref([])
const removeTaskIds = ref([])

const newTask = () => ({
  key: nextKey(),
  id: null,
  title: '',
  subject: '',
  completionCriteria: '',
  estMinutes: 60,
  priority: 2,
  status: 'PENDING',
  completedAt: null,
  more: false
})

const newPhase = (name) => ({
  key: nextKey(),
  id: null,
  name: name || '基础巩固期',
  goal: '',
  tasks: []
})

const phaseMinutes = phase => phase.tasks.reduce((s, t) => s + (Number(t.estMinutes) || 0), 0)
const fmtCompleted = s => String(s).replace('T', ' ').slice(0, 16)

/** 把后端 PlanDetailVO 映射为可编辑草稿（带回 phase/task id，供增量更新） */
const applyPlan = (plan) => {
  form.title = plan?.title || ''
  form.deadline = plan?.deadline || ''
  form.goalType = plan?.goalType || 'EXAM'
  const phases = (plan?.phases || []).slice().sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0))
  form.phases = phases.map(p => ({
    key: nextKey(),
    id: p.id,
    name: p.name || '',
    goal: p.goal || '',
    tasks: (p.tasks || []).map(t => ({
      key: nextKey(),
      id: t.id,
      title: t.title || '',
      subject: t.subject || '',
      completionCriteria: t.completionCriteria || '',
      estMinutes: t.estMinutes == null ? 60 : t.estMinutes,
      priority: t.priority == null ? 2 : t.priority,
      status: t.status || 'PENDING',
      completedAt: t.completedAt || null,
      more: !!(t.subject || t.completionCriteria)
    }))
  }))
  if (!form.phases.length) {
    form.phases.push(newPhase())
  }
  removePhaseIds.value = []
  removeTaskIds.value = []
}

const load = async () => {
  if (!localId.value) {
    form.phases.push(newPhase())
    return
  }
  loading.value = true
  try {
    const plan = await getPlan(localId.value)
    applyPlan(plan)
  } finally {
    loading.value = false
  }
}

const addTask = phase => { phase.tasks.push(newTask()) }

const addPhase = () => {
  form.phases.push(newPhase(`第 ${form.phases.length + 1} 阶段`))
}

const removePhase = (pi) => {
  const phase = form.phases[pi]
  if (phase.tasks.some(t => t.status === 'DONE')) {
    ElMessage.warning('该阶段下有已打卡任务，不能删除整个阶段')
    return
  }
  if (form.phases.length <= 1) {
    ElMessage.warning('至少保留 1 个阶段')
    return
  }
  if (phase.id) removePhaseIds.value.push(phase.id)
  form.phases.splice(pi, 1)
}

const removeTask = (phase, ti) => {
  const task = phase.tasks[ti]
  if (task.status === 'DONE') {
    ElMessage.warning('已完成任务不可删除')
    return
  }
  if (task.id) removeTaskIds.value.push(task.id)
  phase.tasks.splice(ti, 1)
}

/** 前端先拦一道：后端 ManualPlanCreateRequest / ManualTreeUpdateRequest 仍有 @NotBlank 硬校验 */
const validate = () => {
  if (!form.title || !form.title.trim()) {
    ElMessage.warning('请填写目标标题')
    return false
  }
  if (!form.deadline) {
    ElMessage.warning('请选择考试 / 截止日期')
    return false
  }
  for (const p of form.phases) {
    if (!p.name || !p.name.trim()) {
      ElMessage.warning('存在空阶段名，请补全或删除')
      return false
    }
    for (const t of p.tasks) {
      if (!t.title || !t.title.trim()) {
        ElMessage.warning('存在空标题任务，请补全或删除')
        return false
      }
    }
  }
  return true
}

const buildPayload = () => ({
  phases: form.phases.map(p => ({
    ...(p.id ? { id: p.id } : {}),
    name: p.name.trim(),
    goal: p.goal || null,
    tasks: p.tasks.map(t => ({
      ...(t.id ? { id: t.id } : {}),
      title: t.title.trim(),
      subject: t.subject || null,
      completionCriteria: t.completionCriteria || null,
      estMinutes: t.estMinutes == null ? 60 : t.estMinutes,
      priority: t.priority == null ? 2 : t.priority
    }))
  })),
  removePhaseIds: removePhaseIds.value,
  removeTaskIds: removeTaskIds.value
})

/** 首次落库：只带目标三要素，树由 updateManualTree 统一写入 */
const ensureId = async () => {
  if (localId.value) return localId.value
  const created = await createManualPlan({
    title: form.title.trim(),
    deadline: form.deadline,
    goalType: form.goalType
  })
  localId.value = created.id
  return localId.value
}

const saveDraft = async () => {
  if (!validate()) return
  savingDraft.value = true
  try {
    const id = await ensureId()
    const updated = await updateManualTree(id, buildPayload())
    applyPlan(updated)
    ElMessage.success('草稿已保存，可以随时回来继续编辑')
    emit('saved', id)
  } catch {
    /* 拦截器已提示 */
  } finally {
    savingDraft.value = false
  }
}

const confirmPlan = async () => {
  if (!validate()) return
  confirming.value = true
  try {
    const id = await ensureId()
    await updateManualTree(id, buildPayload())
    await confirmManualPlan(id)
    ElMessage.success('计划已确认，去任务列表打卡吧')
    emit('confirmed', id)
  } catch {
    /* 拦截器已提示 */
  } finally {
    confirming.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.mpe-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}

/* ---------- 头部 ---------- */
.mpe-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.mpe-head h2 {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 22px;
  font-weight: 700;
  color: var(--sg-brown);
}
.mpe-head p {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--sg-brown-2);
}
.mpe-draft-tag {
  padding: 4px 12px;
  border-radius: 999px;
  background: rgba(185, 223, 200, 0.4);
  color: #3f7d5a;
  font-size: 12px;
  font-weight: 600;
  font-family: var(--sg-font-round);
}

/* ---------- 目标信息 ---------- */
.mpe-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 16px 20px;
  padding: 18px 20px;
}
.mpe-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 180px;
}
.mpe-field-title { flex: 1; min-width: 260px; }
.mpe-field label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--sg-brown-2);
  font-family: var(--sg-font-round);
}
.mpe-field label i { color: var(--sg-coral-deep); font-style: normal; }
.mpe-date { width: 100%; }
.mpe-select { width: 140px; }

.mpe-meta :deep(.el-input__wrapper),
.mpe-phase :deep(.el-input__wrapper),
.mpe-phase :deep(.el-textarea__inner) {
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.75);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.14) inset;
}
.mpe-meta :deep(.el-input__wrapper.is-focus),
.mpe-phase :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px var(--sg-coral) inset;
}
.mpe-phase :deep(.el-input__inner),
.mpe-meta :deep(.el-input__inner) {
  font-family: var(--sg-font);
  color: var(--sg-brown);
}

/* ---------- 阶段卡 ---------- */
.mpe-phase { padding: 16px 18px 12px; }
.mpe-phase-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.mpe-phase-index {
  width: 26px;
  height: 26px;
  border-radius: 9px;
  background: linear-gradient(135deg, var(--sg-coral), var(--sg-peach));
  color: #fff;
  font-size: 13px;
  font-weight: 700;
  font-family: var(--sg-font-round);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.mpe-phase-name { flex: 1; min-width: 200px; }
.mpe-phase-sum {
  font-size: 12px;
  color: var(--sg-brown-3);
  flex-shrink: 0;
}
.mpe-text-del {
  border: none;
  background: transparent;
  color: #c25a56;
  font-size: 12.5px;
  cursor: pointer;
  font-family: var(--sg-font-round);
  padding: 4px 6px;
  border-radius: 8px;
}
.mpe-text-del:hover { background: rgba(243, 167, 163, 0.18); }
.mpe-phase-goal { margin-top: 8px; }

/* ---------- 任务行 ---------- */
.mpe-tasks {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 12px;
}
.mpe-task {
  border-radius: 14px;
  background: rgba(255, 251, 244, 0.82);
  border: 1px solid var(--sg-line);
  padding: 8px 12px;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, background 0.15s ease;
}
.mpe-task:hover {
  border-color: rgba(243, 167, 163, 0.42);
  box-shadow: 0 4px 14px rgba(120, 90, 60, 0.07);
}
.mpe-task.done {
  background: rgba(185, 223, 200, 0.2);
  border-color: rgba(185, 223, 200, 0.65);
}
.mpe-task-main {
  display: flex;
  align-items: center;
  gap: 8px;
}
.mpe-task-dot {
  width: 18px;
  height: 18px;
  border-radius: 6px;
  border: 1.6px solid rgba(91, 70, 54, 0.22);
  background: #fff;
  color: #fff;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.mpe-task-dot.done { background: var(--sg-mint-deep); border-color: var(--sg-mint-deep); }

/* 标题：平时像正文，hover / 聚焦才浮出输入框 */
.mpe-task-title { flex: 1 1 200px; min-width: 0; }
.mpe-task-title :deep(.el-input__wrapper) {
  background: transparent;
  box-shadow: none;
  border-radius: 10px;
  padding: 0 8px;
  transition: background 0.15s ease, box-shadow 0.15s ease;
}
.mpe-task-title :deep(.el-input__wrapper:hover) { background: rgba(255, 255, 255, 0.7); }
.mpe-task-title :deep(.el-input__wrapper.is-focus) {
  background: #fff;
  box-shadow: 0 0 0 1.5px var(--sg-coral) inset;
}
.mpe-task-title :deep(.el-input__inner) {
  height: 34px;
  font-size: 14px;
  font-weight: 500;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}
.mpe-task-title :deep(.el-input__inner::placeholder) {
  color: var(--sg-brown-3);
  font-weight: 400;
}

/* 时长胶囊 */
.mpe-min-wrap {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex-shrink: 0;
  height: 34px;
  padding: 0 10px 0 2px;
  border-radius: 10px;
  background: rgba(246, 201, 140, 0.18);
}
.mpe-min { width: 92px; flex-shrink: 0; }
.mpe-min :deep(.el-input__wrapper) {
  padding-left: 6px;
  padding-right: 40px;
  background: transparent;
  box-shadow: none;
}
.mpe-min :deep(.el-input__inner) {
  font-size: 13px;
  font-weight: 700;
  color: var(--sg-brown);
  text-align: right;
  font-family: var(--sg-font-round);
}
/* 右侧上下箭头：去掉自带底色块，避免压住数字 */
.mpe-min :deep(.el-input-number__increase),
.mpe-min :deep(.el-input-number__decrease) {
  width: 26px;
  background: transparent;
  border: none;
  color: var(--sg-brown-3);
  transition: color 0.15s ease;
}
.mpe-min :deep(.el-input-number__increase:hover),
.mpe-min :deep(.el-input-number__decrease:hover) {
  color: var(--sg-coral-deep);
  background: rgba(91, 70, 54, 0.06);
}
.mpe-min :deep(.el-input-number__increase) { border-radius: 0 10px 0 0; }
.mpe-min :deep(.el-input-number__decrease) { border-radius: 0 0 10px 0; }
.mpe-min-unit { font-size: 11.5px; color: var(--sg-brown-2); flex-shrink: 0; }

/* 行内文字操作 */
.mpe-task-ops { display: inline-flex; align-items: center; gap: 2px; flex-shrink: 0; }
.mpe-link {
  border: none;
  background: transparent;
  color: var(--sg-brown-2);
  font-size: 12.5px;
  cursor: pointer;
  padding: 5px 8px;
  border-radius: 8px;
  font-family: var(--sg-font-round);
  flex-shrink: 0;
  transition: background 0.15s ease, color 0.15s ease;
}
.mpe-link:hover { background: rgba(91, 70, 54, 0.07); color: var(--sg-brown); }
.mpe-link.danger { color: #c25a56; }
.mpe-link.danger:hover { background: rgba(243, 167, 163, 0.18); }
.mpe-link.danger:disabled { color: var(--sg-brown-3); cursor: not-allowed; opacity: 0.6; }

/* 折叠区：淡纸感小托盘 */
.mpe-task-extra {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 8px;
  margin-left: 26px;
  padding: 10px 12px;
  border-radius: 12px;
  background: rgba(255, 251, 244, 0.6);
  border: 1px dashed rgba(91, 70, 54, 0.14);
}
.mpe-task-extra :deep(.el-input) { flex: 1; min-width: 160px; }
.mpe-task-extra :deep(.el-input__wrapper) {
  border-radius: 10px;
  background: #fff;
  box-shadow: 0 0 0 1.4px rgba(91, 70, 54, 0.12) inset;
}
.mpe-task-extra :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px var(--sg-coral) inset;
}
.mpe-priority { width: 120px; flex-shrink: 0; }
.mpe-task-done-tip {
  margin: 6px 0 0;
  padding-left: 26px;
  font-size: 11.5px;
  color: var(--sg-brown-3);
}
.mpe-task-empty {
  padding: 18px;
  text-align: center;
  font-size: 12.5px;
  color: var(--sg-brown-3);
  border: 1.5px dashed rgba(91, 70, 54, 0.16);
  border-radius: 14px;
}
.mpe-phase-actions { margin-top: 10px; }
.mpe-add-task { height: 32px; padding: 0 14px; font-size: 13px; }

/* ---------- 添加阶段 ---------- */
.mpe-add-phase {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 44px;
  border: 1.5px dashed rgba(91, 70, 54, 0.2);
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.45);
  color: var(--sg-brown-2);
  font-family: var(--sg-font-round);
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}
.mpe-add-phase:hover {
  background: rgba(255, 251, 244, 0.85);
  border-color: var(--sg-coral);
  color: var(--sg-coral-deep);
}

/* ---------- 底部 ---------- */
.mpe-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 4px;
  padding-top: 4px;
  flex-wrap: wrap;
}
.mpe-footer-right { display: flex; gap: 10px; }
.mpe-footer .sg-btn { height: 42px; padding: 0 22px; }
.mpe-footer .sg-btn:disabled { opacity: 0.6; cursor: not-allowed; }

@media (max-width: 720px) {
  .mpe-task-main { flex-wrap: wrap; }
  .mpe-task-title { flex-basis: 100%; }
  .mpe-footer-right { width: 100%; }
  .mpe-footer-right .sg-btn { flex: 1; }
}
</style>
