<template>
  <div v-if="v && v.control !== 'NONE'" class="stage-control">
    <!-- 四类目标大类（后端 GOAL_TYPE_CHOICE / 兜底） -->
    <div v-if="v.control === 'GOAL_TYPE_CHOICE'" class="goal-type-choice">
      <button
        v-for="opt in options"
        :key="opt.label + (opt.value || opt.goalType || '')"
        type="button"
        class="goal-card"
        :disabled="busy"
        @click="pickGoalCard(opt)"
      >
        <b>{{ opt.label }}</b>
        <small v-if="opt.hint">{{ opt.hint }}</small>
      </button>
    </div>

    <!-- LLM 候选卡（后端 GOAL_TYPE_SUGGEST） -->
    <div v-else-if="v.control === 'GOAL_TYPE_SUGGEST'" class="goal-type-choice">
      <button
        v-for="opt in options"
        :key="opt.label + (opt.value || opt.goalType || '')"
        type="button"
        class="goal-card suggest"
        :disabled="busy"
        @click="pickGoalCard(opt)"
      >
        <b>{{ opt.label }}</b>
        <span v-if="opt.confidence != null" class="confidence">{{ Math.round(Number(opt.confidence) * 100) }}%</span>
        <small v-if="opt.reason" class="reason">{{ opt.reason }}</small>
      </button>
    </div>

    <!-- EXAM_PROFILE：字段 / 科目 输入 -->
    <div v-else-if="v.control === 'EXAM_PROFILE_INPUT'" class="exam-profile">
      <div v-if="v.payload?.notice" class="notice-tip">⚠ {{ v.payload.notice }}</div>

      <!-- 字段填写 -->
      <div v-if="v.payload?.mode === 'FIELDS' && v.payload.fields?.length" class="profile-fields">
        <div v-for="f in v.payload.fields" :key="f.key" class="field-row">
          <label>{{ f.label }}</label>
          <el-input
            :model-value="profileFieldValues[f.key]"
            size="small"
            :placeholder="'请填写' + f.label"
            :disabled="busy"
            @update:model-value="profileFieldValues[f.key] = $event"
          />
        </div>
        <el-button type="primary" size="small" :loading="busy" :disabled="!canSubmitFields" @click="submitFields">
          保存信息 →
        </el-button>
      </div>

      <!-- v2：配置声明的待问维度（学段/备考段/已过科目/目标强度） -->
      <div v-else-if="v.payload?.mode === 'DIMENSION' && v.payload.pendingDimension" class="dimension-pick">
        <div class="dim-label">{{ v.payload.pendingDimension.label }}</div>
        <div class="chips">
          <button
            v-for="opt in v.payload.pendingDimension.options"
            :key="opt"
            type="button"
            class="chip"
            :class="{ sel: dimPicked.includes(opt) }"
            :disabled="busy"
            @click="dimOption(opt)"
          >
            {{ opt }}
          </button>
        </div>
        <div v-if="v.payload.pendingDimension.multi" class="row-actions">
          <el-button type="primary" size="small" :loading="busy" :disabled="!canSubmitDimension" @click="submitDimension">
            确认该项 →
          </el-button>
        </div>
      </div>

      <!-- 科目输入（文本多行） -->
      <div v-else class="subject-input-area">
        <div v-if="v.payload?.subjectSuggestion?.length" class="suggestion">
          <small>常见科目提示（仅供参考）：</small>
          <div class="suggestion-chips">
            <span v-for="s in v.payload.subjectSuggestion" :key="s" class="sug-chip">{{ s }}</span>
          </div>
        </div>
        <el-input
          v-model="subjectTextDraft"
          type="textarea"
          :rows="3"
          resize="none"
          maxlength="1000"
          show-word-limit
          placeholder="按「政治｜英语一｜数学一｜专业课」的格式输入科目，可写多行"
        />
        <div class="row-actions">
          <el-button
            type="primary"
            size="small"
            :loading="busy"
            :disabled="!subjectTextDraft.trim()"
            @click="submitExamSubjects"
          >
            确认科目 →
          </el-button>
        </div>
      </div>
    </div>

    <!-- EXAM_PROFILE：科目确认卡 -->
    <div v-else-if="v.control === 'EXAM_PROFILE_CONFIRM'" class="exam-profile">
      <div v-if="v.payload?.notice" class="notice-tip">⚠ {{ v.payload.notice }}</div>
      <div class="subjects-confirm">
        <div v-for="s in v.payload?.subjects || []" :key="s.name" class="subject-pill">
          {{ s.name }}
        </div>
      </div>
      <div class="row-actions">
        <el-button size="small" :disabled="busy" @click="rejectExamSubjects">重新输入</el-button>
        <el-button type="primary" size="small" :loading="busy" :disabled="busy" @click="acceptExamSubjects">
          确认科目 →
        </el-button>
      </div>
    </div>

    <!-- 单选 / 多选 chip（旧控件兜底） -->
    <div v-else-if="v.control === 'CHIPS'" class="chips">
      <button
        v-for="opt in options"
        :key="opt.label + (opt.value || '')"
        type="button"
        class="chip"
        :class="{ sel: isPicked(opt) }"
        :title="opt.hint || ''"
        :disabled="busy"
        @click="pickChip(opt, v.multi)"
      >
        {{ opt.label }}
      </button>
      <button
        v-if="v.multi"
        type="button"
        class="chip sel"
        :disabled="busy || !picked.length"
        @click="submitMulti"
      >
        确认 →
      </button>
    </div>

    <!-- v2：分模块自评网格（模块清单与三态由后端下发，不硬编码） -->
    <div v-else-if="v.control === 'DIAGNOSIS_GRID'" class="diagnosis-grid">
      <div class="diag-head">
        <small>共 {{ diagModules.length }} 个模块，已选 {{ diagPickedCount }} 个</small>
        <button type="button" class="link-btn" :disabled="busy" @click="allDiagWeak">全部没学过</button>
      </div>
      <div v-for="m in diagModules" :key="m" class="diag-row">
        <span class="diag-name">{{ m }}</span>
        <span class="diag-states">
          <button
            v-for="st in diagStateOptions"
            :key="st"
            type="button"
            class="state-btn"
            :class="{ sel: diagStates[m] === st }"
            :disabled="busy"
            @click="setDiag(m, st)"
          >
            {{ st }}
          </button>
        </span>
      </div>
      <div class="row-actions">
        <el-button size="small" :disabled="busy" @click="skipDiagnosis">跳过</el-button>
        <el-button type="primary" size="small" :loading="busy" @click="submitDiagnosis">完成</el-button>
      </div>
    </div>

    <!-- 带说明的竖排单选 -->
    <div v-else-if="v.control === 'CHOICE_LIST'" class="choice-list">
      <button
        v-for="opt in options"
        :key="opt.value || opt.label"
        type="button"
        class="choice"
        :class="{ sel: picked.includes(opt.value) }"
        :disabled="busy"
        @click="pickChoice(opt)"
      >
        <span class="c-label">{{ opt.label }}</span>
        <small v-if="opt.hint">{{ opt.hint }}</small>
      </button>
    </div>

    <!-- 科目增删改 -->
    <div v-else-if="v.control === 'SUBJECT_EDITOR'" class="subject-editor">
      <div class="subject-rows">
        <div v-for="(_, i) in subjectDraft" :key="i" class="subject">
          <el-input v-model="subjectDraft[i]" size="small" maxlength="50" placeholder="科目名称" />
          <button type="button" class="x" title="删除" @click="removeSubject(i)">×</button>
        </div>
        <div v-if="!subjectDraft.length" class="empty-tip">还没有科目，至少保留 1 项才能继续</div>
      </div>
      <div class="row-actions">
        <el-input
          v-model="newSubject"
          size="small"
          class="add-input"
          maxlength="50"
          placeholder="＋ 添加科目（回车）"
          @keyup.enter="addSubject"
        />
        <el-button size="small" @click="addSubject">添加</el-button>
        <el-button
          size="small"
          type="primary"
          :loading="busy"
          :disabled="!canConfirmSubjects"
          @click="confirmSubjects"
        >
          确认科目 →
        </el-button>
      </div>
    </div>

    <!-- 日期：确认卡 + 快选 + 日期选择器 -->
    <div v-else-if="v.control === 'DATE_PICKER'" class="date-ctl">
      <div v-if="pendingConfirm" class="confirm-card">
        <div class="cc-main">
          <b>{{ pendingConfirm.display }}</b>
          <small>解析结果需要你确认后才写入计划</small>
        </div>
        <el-button
          type="primary"
          size="small"
          :loading="busy"
          @click="$emit('confirm', { opKind: 'ACCEPT_DEADLINE', payload: {} })"
        >
          确认日期
        </el-button>
      </div>

      <div class="chips">
        <button type="button" class="chip" :disabled="busy" @click="$emit('send', quickDec)">{{ quickDec }}</button>
        <button type="button" class="chip" :class="{ sel: pickerOpen }" @click="pickerOpen = !pickerOpen">
          选择日期
        </button>
        <template v-if="pickerOpen">
          <el-date-picker
            v-model="dateDraft"
            type="date"
            size="small"
            value-format="YYYY-MM-DD"
            placeholder="选择考试日期"
            :disabled-date="isPastDate"
            style="width: 168px"
          />
          <button type="button" class="chip sel" :disabled="busy || !dateDraft" @click="submitDate">确认</button>
        </template>
      </div>
    </div>

    <!-- 数字（每周投入） -->
    <div v-else-if="v.control === 'NUMBER'" class="number-ctl">
      <div class="num-row">
        <el-input-number
          v-model="hoursDraft"
          size="small"
          :min="v.min ?? 0.5"
          :max="v.max ?? 70"
          :step="v.step ?? 0.5"
          controls-position="right"
        />
        <span class="unit">{{ v.unit || '小时/周' }}</span>
      </div>
      <div class="chips">
        <button
          v-for="h in v.options || []"
          :key="optKey(h)"
          type="button"
          class="chip"
          :class="{ sel: Number(hoursDraft) === Number(optValue(h)) }"
          :disabled="busy"
          @click="submitHours(optValue(h))"
        >
          {{ optLabel(h) }} 小时/周
        </button>
        <button type="button" class="chip sel" :disabled="busy" @click="submitHours()">确认 →</button>
      </div>
    </div>

    <!-- 长文本（教材目录，可跳过） -->
    <div v-else-if="v.control === 'TEXTAREA'" class="text-ctl">
      <el-input
        v-model="materialDraft"
        type="textarea"
        :rows="4"
        resize="none"
        :maxlength="v.maxLength || 5000"
        show-word-limit
        placeholder="粘贴教材目录 / 考纲要点，用于把任务拆得更细"
      />
      <div class="row-actions">
        <el-button size="small" type="primary" :disabled="busy || !materialDraft.trim()" @click="submitMaterial">
          保存目录
        </el-button>
        <el-button size="small" :disabled="busy" @click="$emit('confirm', { opKind: 'SKIP_MATERIAL', payload: {} })">
          跳过这一步
        </el-button>
      </div>
    </div>

    <!-- 摘要核对 -->
    <div v-else-if="v.control === 'SUMMARY'" class="summary">
      <div v-for="row in rows" :key="row.key" class="sum-row" :class="{ lack: !row.value }">
        <span class="sum-label">{{ row.label }}</span>
        <b class="sum-value">{{ row.value || row.empty }}</b>
        <el-button
          link
          type="primary"
          size="small"
          :disabled="busy"
          @click="$emit('confirm', { opKind: 'GOTO_SLOT', payload: { field: row.key } })"
        >
          修改
        </el-button>
      </div>
      <div v-if="missing.length" class="lack-tip">还差：{{ missingText }}（补齐后才能生成）</div>
      <div class="row-actions">
        <el-button type="primary" :loading="busy" :disabled="missing.length > 0" @click="$emit('generate')">
          生成计划 →
        </el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { GOAL_TYPE_OPTIONS, resolveGoalType, slotRows } from './chatText'

const props = defineProps({
  view: { type: Object, default: null },
  slots: { type: Object, default: () => ({}) },
  stage: { type: String, default: '' },
  busy: { type: Boolean, default: false },
  pendingConfirm: { type: Object, default: null },
  missing: { type: Array, default: () => [] }
})
const emit = defineEmits(['confirm', 'send', 'generate'])

const picked = ref([])
const subjectDraft = ref([])
const newSubject = ref('')
const dateDraft = ref('')
const pickerOpen = ref(false)
const hoursDraft = ref(8)
const materialDraft = ref('')

/* ---------------- EXAM_PROFILE 相关草稿 ---------------- */
const profileFieldValues = ref({})
const subjectTextDraft = ref('')
const canSubmitFields = computed(() => {
  const fields = v.value?.payload?.fields || []
  if (!fields.length) return false
  return fields.every(f => {
    const val = profileFieldValues.value[f.key]
    return val && String(val).trim()
  })
})

const MISSING_TEXT = {  goalType: '目标类型',
  title: '计划名称',
  subjects: '备考科目',
  deadline: '考试日期',
  weeklyHours: '每周投入',
  baseLevel: '基础水平'
}
const missingText = computed(() => props.missing.map(k => MISSING_TEXT[k] || k).join('、'))

/** 兜底视图兜住“后端只下发 control 不下发 options”的情况 */
const v = computed(() => {
  if (!props.view) return null
  if (props.view.control === 'CHIPS' && !props.view.options?.length) {
    return { ...props.view, options: GOAL_TYPE_OPTIONS }
  }
  return props.view
})

const options = computed(() => v.value?.options || [])
const rows = computed(() => slotRows(props.slots))

/* ---------------- v2：维度逐问 / 诊断网格 ---------------- */
const dimPicked = ref([])
const dimOption = (opt) => {
  const pending = v.value?.payload?.pendingDimension
  if (!pending?.key) return
  if (!pending.multi) {
    emit('confirm', { opKind: 'SET_EXAM_DIMENSIONS', payload: { [pending.key]: opt } })
    return
  }
  const i = dimPicked.value.indexOf(opt)
  if (i >= 0) dimPicked.value.splice(i, 1)
  else dimPicked.value.push(opt)
}
const canSubmitDimension = computed(() => dimPicked.value.length > 0 && !props.busy)
const submitDimension = () => {
  const pending = v.value?.payload?.pendingDimension
  if (!pending?.key || !dimPicked.value.length) return
  emit('confirm', { opKind: 'SET_EXAM_DIMENSIONS', payload: { [pending.key]: dimPicked.value.join('、') } })
}

const diagStates = ref({})
const diagModules = computed(() => v.value?.payload?.modules || [])
const diagStateOptions = computed(() => v.value?.payload?.states || [])
const parseDiagnosis = (text) => {
  const map = {}
  String(text || '').split(/[,，;；\n]+/).forEach((part) => {
    const idx = part.indexOf(':') >= 0 ? part.indexOf(':') : part.indexOf('：')
    if (idx > 0) map[part.slice(0, idx).trim()] = part.slice(idx + 1).trim()
  })
  return map
}
watch(
  () => v.value?.payload?.modules,
  (mods) => {
    if (!mods?.length) return
    const selected = parseDiagnosis(v.value?.payload?.selected)
    const next = {}
    mods.forEach((m) => { next[m] = selected[m] || '' })
    diagStates.value = next
  },
  { immediate: true }
)
const diagPickedCount = computed(() => Object.values(diagStates.value).filter(Boolean).length)
const setDiag = (module, state) => { diagStates.value[module] = state }
const allDiagWeak = () => {
  const weakest = diagStateOptions.value[0]
  if (!weakest) return
  const next = {}
  diagModules.value.forEach((m) => { next[m] = weakest })
  diagStates.value = next
}
const submitDiagnosis = () => {
  const parts = diagModules.value.filter((m) => diagStates.value[m]).map((m) => `${m}:${diagStates.value[m]}`)
  emit('confirm', { opKind: 'SET_DIAGNOSIS', payload: { moduleDiagnosis: parts.join(',') } })
}
const skipDiagnosis = () => {
  emit('confirm', { opKind: 'SET_DIAGNOSIS', payload: { moduleDiagnosis: '' } })
}
const canConfirmSubjects = computed(
  () => subjectDraft.value.filter(s => String(s).trim()).length > 0 && !props.busy
)
const quickDec = `${new Date().getFullYear() + 1}年12月`

const isPastDate = date => date.getTime() < Date.now() - 86400000

const isPicked = opt => picked.value.includes(opt.value ?? opt.label)

/** 兼容后端下发的 options：可能是纯值（string/number），也可能是 ChatOption 对象 */
const optValue = item => {
  if (item == null) return null
  if (typeof item === 'object') return item.value ?? item.label ?? item
  return item
}
const optLabel = item => {
  if (item == null) return ''
  if (typeof item === 'object') return item.label ?? item.value ?? String(item)
  return String(item)
}
const optKey = item => {
  const v = optValue(item)
  return v != null ? String(v) : String(item)
}

/** 换阶段（或换控件类型）时重置本地草稿，避免把上一步的选择带进来 */
const resetDraft = () => {
  picked.value = []
  pickerOpen.value = false
  dateDraft.value = ''
  newSubject.value = ''
  subjectDraft.value = (props.slots?.subjects || []).map(s => String(s))
  hoursDraft.value = Number(props.slots?.weeklyHours) > 0 ? Number(props.slots.weeklyHours) : 8
  materialDraft.value = props.slots?.referenceMaterial || ''
  profileFieldValues.value = {}
  subjectTextDraft.value = ''
}
watch(() => [props.stage, v.value?.control], resetDraft, { immediate: true })

/* ------------------------------ 提交 ------------------------------ */

const pickChip = (opt, multi) => {
  const value = opt.value ?? opt.label
  if (multi) {
    picked.value = picked.value.includes(value)
      ? picked.value.filter(x => x !== value)
      : [...picked.value, value]
    return
  }
  if (['IDLE', 'GOAL_TYPE'].includes(props.stage)) {
    emit('confirm', {
      opKind: 'SET_GOAL_TYPE',
      payload: { goalType: resolveGoalType(opt), goalTypeLabel: opt.label }
    })
    return
  }
  if (v.value?.opKind) {
    emit('confirm', { opKind: v.value.opKind, payload: { ...(v.value.payload || {}), value } })
    return
  }
  // 后端没给 opKind 时退化成文本通道，由服务端关键词规则理解，不至于点不动
  emit('send', opt.label)
}

const submitMulti = () => {
  const labels = options.value.filter(o => picked.value.includes(o.value ?? o.label))
  if (!v.value?.opKind) {
    // 后端未声明 opKind 时不猜测操作类型，退化为文本通道，避免触发 400
    emit('send', labels.map(o => o.label).join('、'))
    return
  }
  emit('confirm', { opKind: v.value.opKind, payload: { values: picked.value, labels: labels.map(o => o.label) } })
}

const pickChoice = opt => {
  picked.value = [opt.value ?? opt.label]
  if (props.stage === 'ASSESS') {
    emit('confirm', { opKind: 'SET_BASE_LEVEL', payload: { baseLevel: opt.value } })
    return
  }
  if (!v.value?.opKind) {
    // 同上：未声明 opKind 时走文本通道，不发送后端不支持的 SET_CHOICE
    emit('send', opt.label)
    return
  }
  emit('confirm', { opKind: v.value.opKind, payload: { value: opt.value ?? opt.label, label: opt.label } })
}

const addSubject = () => {
  const value = newSubject.value.trim()
  if (!value) return
  if (value.length > 50) {
    ElMessage.warning('科目名最长 50 字')
    return
  }
  if (subjectDraft.value.some(s => s === value)) {
    ElMessage.warning('该科目已在列表里')
    return
  }
  subjectDraft.value.push(value)
  newSubject.value = ''
}

const removeSubject = index => {
  if (subjectDraft.value.length <= 1) {
    ElMessage.warning('至少保留 1 个科目')
    return
  }
  subjectDraft.value.splice(index, 1)
}

const confirmSubjects = () => {
  const list = subjectDraft.value.map(s => String(s).trim()).filter(Boolean)
  if (!list.length) {
    ElMessage.warning('至少添加 1 个科目')
    return
  }
  emit('confirm', { opKind: 'SET_SUBJECTS', payload: { subjects: list } })
}

const submitDate = () => {
  if (!dateDraft.value) return
  emit('confirm', { opKind: 'SET_DEADLINE', payload: { deadline: dateDraft.value } })
}

const submitHours = value => {
  const hours = Number(value ?? hoursDraft.value)
  if (!Number.isFinite(hours) || hours < 0.5 || hours > 70) {
    ElMessage.warning('每周投入需在 0.5~70 小时之间')
    return
  }
  emit('confirm', { opKind: 'SET_HOURS', payload: { weeklyHours: hours } })
}

const submitMaterial = () => {
  const text = materialDraft.value.trim()
  if (!text) return
  emit('confirm', { opKind: 'SET_MATERIAL', payload: { referenceMaterial: text } })
}

/* ---------------- EXAM_PROFILE / GOAL_TYPE_SUGGEST 提交 ---------------- */

/** GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST 点击卡片 */
const pickGoalCard = opt => {
  const goalType = opt.goalType || opt.value
  if (!goalType) {
    ElMessage.warning('无效的目标类型选项')
    return
  }
  emit('confirm', {
    opKind: 'SET_GOAL_TYPE',
    payload: {
      goalType,
      goalTypeLabel: opt.label || ''
    }
  })
}

/** EXAM_PROFILE_INPUT mode=FIELDS：保存考试信息 */
const submitFields = () => {
  if (!canSubmitFields.value) return
  const fields = {}
  for (const [k, v] of Object.entries(profileFieldValues.value)) {
    const val = String(v || '').trim()
    if (val) fields[k] = val
  }
  if (!Object.keys(fields).length) return
  emit('confirm', { opKind: 'SET_EXAM_FIELDS', payload: { fields } })
}

/** EXAM_PROFILE_INPUT mode=SUBJECTS：输入科目后直接发文本 */
const submitExamSubjects = () => {
  const text = subjectTextDraft.value.trim()
  if (!text) return
  emit('send', text)
}

/** EXAM_PROFILE_CONFIRM：确认科目 */
const acceptExamSubjects = () => {
  emit('confirm', { opKind: 'ACCEPT_EXAM_SUBJECTS', payload: {} })
}

/** EXAM_PROFILE_CONFIRM：重新输入 */
const rejectExamSubjects = () => {
  emit('confirm', { opKind: 'REJECT_EXAM_SUBJECTS', payload: {} })
}
</script>

<style scoped>
.stage-control { padding: 0 18px 12px; }

.dimension-pick .dim-label { font-weight: 600; margin-bottom: 8px; }
.diagnosis-grid .diag-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.diagnosis-grid .diag-row {
  display: flex; justify-content: space-between; align-items: center; gap: 8px;
  padding: 6px 0; border-bottom: 1px dashed #eef2f7;
}
.diagnosis-grid .diag-name { font-size: 13px; color: #334155; }
.diagnosis-grid .diag-states { display: flex; gap: 6px; flex-shrink: 0; }
.diagnosis-grid .state-btn {
  border: 1px solid #dce4ed; background: #fff; border-radius: 14px;
  padding: 3px 10px; font-size: 12px; cursor: pointer; color: #475569;
}
.diagnosis-grid .state-btn.sel { border-color: #3b82f6; color: #3b82f6; background: #eff6ff; }
.link-btn { border: none; background: none; color: #3b82f6; font-size: 12px; cursor: pointer; padding: 0; }

.chips { display: flex; flex-wrap: wrap; gap: 9px; }
.chip {
  border: 1px solid #dce4ed;
  background: #fff;
  border-radius: 8px;
  padding: 8px 12px;
  color: #405269;
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: border-color .15s, background .15s, color .15s;
}
.chip:hover:not(:disabled) { border-color: #a9c9ea; color: #2878c6; }
.chip.sel {
  border-color: #438bd5;
  color: #2878c6;
  background: #f0f7ff;
}
.chip:disabled { opacity: .55; cursor: not-allowed; }

.choice-list { display: flex; flex-direction: column; gap: 8px; }
.choice {
  text-align: left;
  border: 1px solid #e5eaf0;
  background: #fff;
  border-radius: 9px;
  padding: 10px 13px;
  cursor: pointer;
  font-family: inherit;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.choice:hover:not(:disabled) { border-color: #a9c9ea; }
.choice.sel { border-color: #438bd5; background: #f0f7ff; }
.c-label { font-size: 13px; color: #33465c; font-weight: 600; }
.choice small { color: #98a2af; font-size: 12px; }

.subject-editor .subject-rows { display: flex; flex-direction: column; gap: 8px; }
.subject {
  display: flex; align-items: center; gap: 8px;
  border: 1px solid #e5eaf0; border-radius: 9px; padding: 6px 8px;
  background: #fff;
}
.subject :deep(.el-input__wrapper) { box-shadow: none; padding-left: 2px; }
.subject .x {
  border: 0; background: none; cursor: pointer;
  color: #b3bcc7; font-size: 16px; line-height: 1; padding: 2px 6px;
}
.subject .x:hover { color: #e46a6a; }
.empty-tip { color: #a0a9b5; font-size: 12px; padding: 4px 2px; }

.row-actions { display: flex; align-items: center; gap: 8px; margin-top: 10px; flex-wrap: wrap; }
.add-input { max-width: 200px; }

.confirm-card {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  border: 1px solid #cfe3fa; background: #f5faff;
  border-radius: 10px; padding: 11px 13px; margin-bottom: 10px;
}
.cc-main { display: flex; flex-direction: column; gap: 3px; }
.cc-main b { font-size: 15px; color: #263d58; }
.cc-main small { color: #8a96a6; font-size: 11px; }

.date-ctl .chips { align-items: center; }

.number-ctl .num-row { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; }
.number-ctl .unit { color: #8a96a6; font-size: 12px; }

.text-ctl .row-actions { margin-top: 10px; }

.summary { display: flex; flex-direction: column; }
.sum-row {
  display: grid;
  grid-template-columns: 84px 1fr auto;
  align-items: center;
  gap: 8px;
  padding: 9px 4px;
  border-bottom: 1px solid #f0f2f5;
  font-size: 13px;
}
.sum-label { color: #788699; font-size: 12px; }
.sum-value { font-weight: 500; color: #263445; }
.sum-row.lack .sum-value { color: #c8703a; }
.lack-tip {
  margin-top: 10px; font-size: 12px; color: #b4611f;
  background: #fff8f1; border: 1px solid #f5e1cd; border-radius: 8px; padding: 8px 10px;
}

/* ---------------- 新增控件样式 ---------------- */

/* GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST */
.goal-type-choice {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 10px;
}
.goal-card {
  border: 1px solid #dce4ed;
  background: #fff;
  border-radius: 10px;
  padding: 14px 12px;
  cursor: pointer;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 4px;
  transition: border-color .15s, background .15s;
  font-family: inherit;
}
.goal-card:hover:not(:disabled) { border-color: #438bd5; background: #f5faff; }
.goal-card:disabled { opacity: .55; cursor: not-allowed; }
.goal-card b { font-size: 14px; color: #263445; }
.goal-card small { color: #8a96a6; font-size: 12px; line-height: 1.4; }
.goal-card .confidence {
  align-self: flex-end;
  font-size: 11px;
  color: #438bd5;
  font-weight: 600;
  background: #eaf3fc;
  border-radius: 10px;
  padding: 1px 7px;
}
.goal-card.suggest .reason {
  color: #b4611f;
  font-size: 11px;
  background: #fff8f1;
  border-radius: 5px;
  padding: 4px 6px;
}

/* EXAM_PROFILE */
.exam-profile { display: flex; flex-direction: column; gap: 10px; }
.notice-tip {
  font-size: 11px;
  color: #b4611f;
  background: #fff8f1;
  border: 1px solid #f5e1cd;
  border-radius: 6px;
  padding: 6px 10px;
}
.profile-fields { display: flex; flex-direction: column; gap: 8px; }
.field-row {
  display: grid;
  grid-template-columns: 80px 1fr;
  gap: 10px;
  align-items: center;
}
.field-row label {
  font-size: 12px;
  color: #58687b;
  font-weight: 500;
}

.subject-input-area { display: flex; flex-direction: column; gap: 8px; }
.suggestion small { color: #8a96a6; font-size: 11px; }
.suggestion-chips { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 4px; }
.sug-chip {
  font-size: 11px;
  color: #6d7a8c;
  background: #f0f2f5;
  border-radius: 10px;
  padding: 2px 8px;
}

.subjects-confirm {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.subject-pill {
  font-size: 12px;
  color: #2878c6;
  background: #f0f7ff;
  border: 1px solid #cfe3fa;
  border-radius: 12px;
  padding: 4px 12px;
}
</style>
