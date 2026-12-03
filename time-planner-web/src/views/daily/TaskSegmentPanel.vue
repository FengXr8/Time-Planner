<template>
  <div class="seg-panel" v-if="task?.segments?.length">
    <div
      v-for="seg in task.segments"
      :key="seg.id"
      class="seg-row"
    >
      <div
        :class="['seg-check', seg.status === 'DONE' ? 'done' : '', { disabled: isSkipped }]"
        role="checkbox"
        :aria-checked="seg.status === 'DONE'"
        tabindex="0"
        :title="isSkipped ? '任务已跳过，无法调整分段' : ''"
        @click="!isSkipped && toggle(seg)"
        @keydown.enter.prevent="!isSkipped && toggle(seg)"
      >
        <span v-if="seg.status === 'DONE'" class="tick">✓</span>
      </div>
      <span class="seg-label">第 {{ seg.seq }} 段</span>
      <span class="seg-dur">{{ seg.estMinutes }} 分钟</span>
      <span v-if="seg.status === 'DONE'" class="seg-tag done">已完成</span>
      <span v-else class="seg-tag todo">待完成</span>
    </div>

    <div class="seg-foot" v-if="!isSkipped">
      <button type="button" class="mini-link" @click="$emit('adjust-split', task)">调整拆分</button>
      <button type="button" class="mini-link danger" @click="$emit('merge-split', task)">取消拆分</button>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { buildSegmentCheckPayload, segmentLocked } from './taskSegmentCore'

const props = defineProps({
  task: { type: Object, required: true }
})
const emit = defineEmits(['segment-check', 'adjust-split', 'merge-split'])

const isSkipped = computed(() => segmentLocked(props.task))

function toggle(seg) {
  emit('segment-check', buildSegmentCheckPayload(props.task, seg))
}
</script>

<style scoped>
.seg-panel {
  margin: 10px 0 0 18px;
  padding: 10px 12px 10px 18px;
  background: var(--bg-soft, #FFFDF5);
  border: 1px solid rgba(232, 177, 46, 0.18);
  border-left: 3px solid rgba(232, 177, 46, 0.55);
  border-radius: 6px;
  display: flex; flex-direction: column; gap: 6px;
}

.seg-row {
  display: flex; align-items: center; gap: 8px;
  font-size: 13px;
}

.seg-check {
  width: 18px; height: 18px;
  border: 1.5px solid rgba(0, 0, 0, 0.35);
  border-radius: 4px;
  cursor: pointer;
  display: inline-flex; align-items: center; justify-content: center;
  background: #fff;
  transition: background .15s, border-color .15s;
  flex-shrink: 0;
}
.seg-check:hover { border-color: var(--brand, #E8B12E); }
.seg-check.done { background: var(--brand, #E8B12E); border-color: var(--brand, #E8B12E); }
.seg-check.done .tick { color: #fff; font-size: 12px; font-weight: 700; }
.seg-check.disabled { cursor: not-allowed; opacity: 0.55; }

.seg-label { width: 52px; color: var(--text-muted, #666); }
.seg-dur { flex: 1; font-weight: 500; color: var(--text, #222); }

.seg-tag { font-size: 11px; padding: 1px 6px; border-radius: 10px; }
.seg-tag.todo { background: rgba(0,0,0,0.05); color: var(--text-muted, #666); }
.seg-tag.done { background: rgba(62, 155, 111, 0.12); color: #3e9b6f; }

.seg-foot {
  display: flex; justify-content: flex-end; gap: 6px;
  border-top: 1px dashed rgba(0,0,0,0.12);
  padding-top: 6px; margin-top: 4px;
}

.mini-link {
  background: transparent; border: none;
  color: var(--brand, #E8B12E); font-size: 12px;
  cursor: pointer; padding: 2px 6px; border-radius: 4px;
}
.mini-link:hover { text-decoration: underline; }
.mini-link.danger { color: #d9534f; }
</style>
