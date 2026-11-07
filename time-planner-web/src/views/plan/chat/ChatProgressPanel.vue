<template>
  <div class="side-col">
    <section class="panel-card">
      <h3>创建进度 <span class="step-count">第 {{ stepNo }} 步 / 7</span></h3>
      <div class="meter"><i :style="{ width: percent + '%' }" /></div>

      <div v-for="item in stepViews" :key="item.no" class="step" :class="item.state">
        <div class="dot">{{ item.state === 'done' || item.state === 'skipped' ? '✓' : item.no }}</div>
        <div class="step-body">
          <b>{{ item.title }}</b>
          <small v-if="item.sub">{{ item.sub }}</small>
        </div>
      </div>
    </section>

    <section class="panel-card">
      <h3>已收集的信息</h3>
      <div v-for="row in rows" :key="row.key" class="slot">
        <span>{{ row.label }}</span>
        <b :class="{ empty: !row.value }">{{ row.value || row.empty }}</b>
      </div>
    </section>

    <div class="tip">提示：科目建议由智能体整理，请以最新招生目录为准。确认后仍可在计划预览中编辑。</div>

    <div class="actions">
      <a @click="$emit('toForm')">切换到简化表单</a>
      <i>·</i>
      <a @click="$emit('close')">结束本次对话</a>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { formatDeadline } from './chatSessionCore.js'
import { BASE_LEVEL_TEXT, progressPercent, slotRows, stepState, STEPS, currentStep } from './chatText'

const props = defineProps({
  stage: { type: String, default: 'IDLE' },
  slots: { type: Object, default: () => ({}) }
})
defineEmits(['toForm', 'close'])

const stepNo = computed(() => currentStep(props.stage))
const percent = computed(() => progressPercent(props.stage, props.slots))
const rows = computed(() => slotRows(props.slots))

/** 已完成步骤的副文案直接展示已收集到的值，让用户一眼看到“填了什么” */
const valueOf = no => {
  const s = props.slots || {}
  if (no === 1) return s.goalTypeLabel || (s.goalType ? (s.goalType === 'EXAM' ? '升学考试' : '技能学习') : '')
  if (no === 2) return s.title || ''
  if (no === 3) return Array.isArray(s.subjects) ? s.subjects.join(' / ') : ''
  if (no === 4) {
    const parts = []
    if (s.deadline) parts.push(formatDeadline(s.deadline))
    if (Number(s.weeklyHours) > 0) parts.push(`${s.weeklyHours} 小时/周`)
    return parts.join(' · ')
  }
  if (no === 5) return BASE_LEVEL_TEXT[s.baseLevel] || ''
  if (no === 6) return s.referenceMaterial ? '已记录' : ''
  return ''
}

const stepViews = computed(() =>
  STEPS.map(step => {
    const state = stepState(step, props.stage, props.slots)
    let sub = ''
    if (state === 'active') sub = step.activeHint
    else if (state === 'skipped') sub = '已跳过'
    else if (state === 'done') sub = valueOf(step.no)
    return { ...step, state, sub }
  })
)
</script>

<style scoped>
.side-col { display: flex; flex-direction: column; }

.panel-card {
  background: #fff;
  border: 1px solid var(--pc-border, #e8edf2);
  border-radius: 12px;
  box-shadow: 0 4px 16px rgba(39, 56, 74, .03);
  padding: 16px 18px;
  margin-bottom: 14px;
}
.panel-card h3 {
  font-size: 14px;
  margin: 0 0 14px;
  color: #263445;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.step-count { font-size: 12px; color: var(--pc-muted, #8a96a6); font-weight: 400; }

.meter { height: 6px; background: #eef1f4; border-radius: 10px; margin: 2px 0 6px; overflow: hidden; }
.meter i { display: block; height: 100%; background: #438bd5; border-radius: 10px; transition: width .35s ease; }

.step { display: flex; gap: 11px; margin: 13px 0; align-items: flex-start; }
.dot {
  width: 22px; height: 22px; flex: none;
  border-radius: 50%;
  background: #edf0f3; color: #8090a1;
  text-align: center; line-height: 22px; font-size: 11px;
}
.step.done .dot, .step.skipped .dot { background: #e8f5ed; color: #48a26b; }
.step.active .dot { background: #438bd5; color: #fff; }
.step-body { min-width: 0; }
.step b { font-size: 13px; font-weight: 600; color: #33465c; }
.step.active b { color: #2676cb; }
.step small {
  display: -webkit-box;
  color: #98a2af;
  margin-top: 3px;
  font-size: 12px;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.slot {
  display: flex; justify-content: space-between; gap: 10px;
  padding: 8px 0;
  border-bottom: 1px solid #f0f2f5;
  font-size: 12px;
}
.slot:last-child { border-bottom: 0; }
.slot span { color: #788699; flex: none; }
.slot b { font-weight: 500; color: #33465c; text-align: right; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.slot b.empty { color: #b3bcc7; font-weight: 400; }

.tip {
  background: #f4f8fc;
  color: #718198;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 12px;
  line-height: 1.6;
}

.actions { margin: 12px 2px 0; font-size: 12px; color: #a0a9b5; display: flex; gap: 6px; align-items: center; }
.actions a { color: #438bd5; cursor: pointer; }
.actions a:hover { text-decoration: underline; }
.actions i { font-style: normal; color: #cfd6de; }
</style>
