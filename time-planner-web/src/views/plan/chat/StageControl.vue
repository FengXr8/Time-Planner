<template>
  <div v-if="v && v.control !== 'NONE'" class="stage-control">
    <!-- 单选 / 多选 chip -->
    <div v-if="v.control === 'CHIPS'" class="chips">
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
          :key="h"
          type="button"
          class="chip"
          :class="{ sel: Number(hoursDraft) === Number(h) }"
          :disabled="busy"
          @click="submitHours(h)"
        >
          {{ h }} 小时/周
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

const MISSING_TEXT = {
  goalType: '目标类型',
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
const canConfirmSubjects = computed(
  () => subjectDraft.value.filter(s => String(s).trim()).length > 0 && !props.busy
)
const quickDec = `${new Date().getFullYear() + 1}年12月`

const isPastDate = date => date.getTime() < Date.now() - 86400000

const isPicked = opt => picked.value.includes(opt.value ?? opt.label)

/** 换阶段（或换控件类型）时重置本地草稿，避免把上一步的选择带进来 */
const resetDraft = () => {
  picked.value = []
  pickerOpen.value = false
  dateDraft.value = ''
  newSubject.value = ''
  subjectDraft.value = (props.slots?.subjects || []).map(s => String(s))
  hoursDraft.value = Number(props.slots?.weeklyHours) > 0 ? Number(props.slots.weeklyHours) : 8
  materialDraft.value = props.slots?.referenceMaterial || ''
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
</script>

<style scoped>
.stage-control { padding: 0 18px 12px; }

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
</style>
