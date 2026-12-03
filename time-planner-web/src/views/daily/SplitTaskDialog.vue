<template>
  <el-dialog
    v-model="visible"
    class="sg-dialog"
    append-to-body
    :title="adjusting ? '调整拆分' : '拆分任务'"
    width="440px"
    @close="$emit('update:modelValue', false)"
  >
    <div class="split-head">
      <span class="title">{{ task?.title || '—' }}</span>
      <span class="dur">共 {{ task?.estMinutes || 0 }} 分钟</span>
    </div>

    <div class="split-shortcuts">
      <span class="hint">快捷均分（点击后仍可手动修改）</span>
      <div class="shortcuts">
        <button type="button" class="mini-link" :disabled="segments.length === 2" @click="evenSplit(2)">均分 2 段</button>
        <button type="button" class="mini-link" :disabled="segments.length === 3" @click="evenSplit(3)">均分 3 段</button>
        <button type="button" class="mini-link" :disabled="segments.length === 4" @click="evenSplit(4)">均分 4 段</button>
      </div>
    </div>

    <div class="split-rows">
      <div v-for="(m, i) in segments" :key="i" class="split-row">
        <span class="seq">第 {{ i + 1 }} 段</span>
        <el-input-number
          v-model="segments[i]"
          :min="10"
          :max="task?.estMinutes || 9999"
          :controls="false"
          controls-position="right"
          step="10"
          @change="clampOne(i)"
        />
        <span class="unit">分钟</span>
        <button
          v-if="segments.length > 2"
          type="button"
          class="mini-link danger"
          @click="segments.splice(i, 1)"
        >删除</button>
      </div>
      <button
        v-if="segments.length < MAX_SEGMENTS"
        type="button"
        class="mini-link add"
        @click="segments.push(MIN_SEGMENT_MINUTES)"
      >+ 添加一段</button>
      <span v-else class="cap">已达最多 {{ MAX_SEGMENTS }} 段</span>
    </div>

    <div class="split-sum">
      <span class="label">合计</span>
      <span :class="['sum', sumError ? 'bad' : '']">{{ sum }}</span>
      <span class="unit">分钟</span>
      <span v-if="sumError" class="hint">
        差 {{ Math.abs(diff) }} 分钟（请补齐或减少）
      </span>
      <span v-else class="hint ok">✓ 与原时长一致</span>
    </div>

    <template #footer>
      <div class="dlg-footer">
        <button type="button" class="sg-btn ghost" @click="visible = false">取消</button>
        <button type="button" class="sg-btn" :disabled="!canSubmit || loading" @click="submit">
          {{ loading ? '处理中…' : (adjusting ? '确认调整' : '确认拆分') }}
        </button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { splitDailyTask, adjustSplitDailyTask } from '../../api/dailyTask'
import {
  MAX_SEGMENTS,
  MIN_SEGMENT_MINUTES,
  clampSegmentMinutes,
  createSplitDraft,
  evenSplitMinutes,
  splitDiff,
  sumMinutes,
  validateSegments
} from './splitTaskCore'

const props = defineProps({
  modelValue: Boolean,
  task: Object,
  /** 调整拆分时传入现有分段分钟数，普通拆分不传 */
  initialSegments: { type: Array, default: () => null }
})
const emit = defineEmits(['update:modelValue', 'submitted'])

const visible = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})

const adjusting = ref(false)
const segments = ref([])

watch(() => props.modelValue, open => {
  if (!open) return
  const draft = createSplitDraft(props.task, props.initialSegments)
  adjusting.value = draft.adjusting
  segments.value = draft.segments
}, { immediate: true })

const total = computed(() => Number(props.task?.estMinutes) || 0)
const sum = computed(() => sumMinutes(segments.value))
const diff = computed(() => splitDiff(segments.value, props.task?.estMinutes))
const sumError = computed(() => diff.value !== 0)
const validation = computed(() => validateSegments(segments.value, props.task?.estMinutes))
const canSubmit = computed(() => validation.value === null)

function clampOne(i) {
  // 保证每段输入不会低于 10
  segments.value[i] = clampSegmentMinutes(segments.value[i])
}

function evenSplit(k) {
  // 快捷均分只负责填一组初始值，填完每段仍是普通输入框，可随意再改
  const next = evenSplitMinutes(props.task?.estMinutes, k)
  if (!next) {
    ElMessage.warning(`总时长 ${total.value} 分钟无法均分成 ${k} 段（每段需 ≥${MIN_SEGMENT_MINUTES} 分钟）`)
    return
  }
  segments.value = next
}

const loading = ref(false)
async function submit() {
  if (!canSubmit.value) {
    ElMessage.warning(validation.value?.message || '拆分参数不合法')
    return
  }
  loading.value = true
  try {
    const parts = segments.value.map(m => Number(m))
    if (adjusting.value) {
      await adjustSplitDailyTask(props.task.id, parts)
      ElMessage.success(`已调整为 ${parts.length} 段`)
    } else {
      await splitDailyTask(props.task.id, parts)
      ElMessage.success(`已拆分为 ${parts.length} 段`)
    }
    emit('submitted', parts)
    visible.value = false
  } catch (e) {
    // request 层已拦截后端错误码 1013 → ElMessage.error
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.split-head {
  display: flex; justify-content: space-between; align-items: center;
  padding: 10px 14px; margin-bottom: 10px;
  background: var(--bg-soft, #FAF6EC); border-radius: 8px;
  border: 1px solid rgba(232, 177, 46, 0.25);
}
.split-head .title { font-weight: 600; font-size: 14px; }
.split-head .dur { font-size: 12px; color: var(--text-muted, #666); }

.split-shortcuts {
  display: flex; justify-content: space-between; align-items: center;
  margin-bottom: 10px;
}
.split-shortcuts .hint { font-size: 12px; color: var(--text-muted, #888); }
.split-shortcuts .shortcuts { display: flex; gap: 4px; }

.split-rows {
  display: flex; flex-direction: column; gap: 8px;
  padding: 4px 0 2px;
}
.split-row {
  display: flex; align-items: center; gap: 8px;
}
.split-row .seq { width: 56px; font-size: 13px; color: var(--text-muted, #666); }
.split-row :deep(.el-input-number) { width: 130px; }
.split-row .unit { font-size: 13px; color: var(--text-muted, #666); }

button.mini-link {
  background: transparent; border: 1px solid transparent;
  color: var(--brand, #E8B12E); font-size: 12px;
  cursor: pointer; padding: 2px 8px; border-radius: 4px;
  transition: background .15s;
}
button.mini-link:hover:not(:disabled) { background: rgba(232, 177, 46, 0.12); }
button.mini-link:disabled { color: #bbb; cursor: not-allowed; }
button.mini-link.danger { color: #d9534f; }
button.mini-link.danger:hover:not(:disabled) { background: rgba(217, 83, 79, 0.1); }
button.mini-link.add { color: #5281C2; }

.cap { font-size: 12px; color: #aaa; padding: 2px 0 2px 56px; }

.split-sum {
  display: flex; align-items: center; gap: 6px;
  margin-top: 14px; padding: 10px 14px;
  background: var(--bg-soft, #FAF6EC); border-radius: 8px;
  border: 1px solid rgba(232, 177, 46, 0.25);
}
.split-sum .label { font-size: 12px; color: var(--text-muted, #666); margin-right: auto; }
.split-sum .sum { font-size: 15px; font-weight: 600; }
.split-sum .sum.bad { color: #d9534f; }
.split-sum .unit { font-size: 13px; color: var(--text-muted, #666); }
.split-sum .hint { font-size: 12px; color: #d9534f; }
.split-sum .hint.ok { color: #3e9b6f; }
</style>
