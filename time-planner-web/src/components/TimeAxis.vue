<template>
  <div ref="wrapRef" class="axis-wrap">
    <div class="axis" :style="{ height: `${TOTAL_HEIGHT}px` }" @click="onBlankClick">
      <!-- 小时刻度 -->
      <template v-for="h in 24" :key="h">
        <div class="hour-line" :style="{ top: `${(h - 1) * HOUR_HEIGHT}px` }"></div>
        <div class="hour-label" :style="{ top: `${(h - 1) * HOUR_HEIGHT}px` }">
          {{ pad(h - 1) }}:00
        </div>
        <div class="half-line" :style="{ top: `${(h - 1) * HOUR_HEIGHT + HOUR_HEIGHT / 2}px` }"></div>
      </template>

      <!-- 当前时间指示线 -->
      <div v-if="isToday" class="now-line" :style="{ top: `${nowTop}px` }">
        <span class="now-label">{{ nowText }}</span>
      </div>

      <!-- 时间块 -->
      <div
        v-for="b in blocks"
        :key="b.id"
        class="block"
        :style="blockStyle(b)"
        :title="blockTitle(b)"
        @click.stop="emit('edit-block', b)"
      >
        <span v-if="blockHeight(b) >= 34" class="block-text">{{ fmtRange(b) }} {{ b.categoryName }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'

const props = defineProps({
  date: { type: String, required: true },
  blocks: { type: Array, default: () => [] }
})

const emit = defineEmits(['pick-slot', 'edit-block'])

const HOUR_HEIGHT = 56
const TOTAL_HEIGHT = HOUR_HEIGHT * 24
const DEFAULT_DURATION = 30
const SNAP_MINUTES = 5

const wrapRef = ref(null)
const now = ref(new Date())
let timer = null
let autoScrolled = false

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

const isToday = computed(() => props.date === todayStr())
const nowText = computed(() => `${pad(now.value.getHours())}:${pad(now.value.getMinutes())}`)
const nowTop = computed(() => px(now.value.getHours() * 60 + now.value.getMinutes()))

function px(minutes) {
  return (minutes / 60) * HOUR_HEIGHT
}

function timePart(dt) {
  return String(dt || '').replace('T', ' ').substring(11, 16)
}

function datePart(dt) {
  return String(dt || '').substring(0, 10)
}

function minutesOf(dt) {
  const [h, m] = timePart(dt).split(':').map(Number)
  return (h || 0) * 60 + (m || 0)
}

function startMinutes(b) {
  return minutesOf(b.startTime)
}

/** 跨天拆分后，结束日期与归属日期不同则按 24:00 计算 */
function endMinutes(b) {
  const endDate = datePart(b.endTime)
  const blockDate = datePart(b.blockDate)
  if (endDate && blockDate && endDate !== blockDate) return 1440
  return minutesOf(b.endTime)
}

function fmtMinutes(m) {
  if (m >= 1440) return '24:00'
  return `${pad(Math.floor(m / 60))}:${pad(m % 60)}`
}

function fmtRange(b) {
  return `${timePart(b.startTime)}-${fmtMinutes(endMinutes(b))}`
}

function blockHeight(b) {
  return Math.max(4, px(endMinutes(b) - startMinutes(b)) - 1)
}

function blockTitle(b) {
  return `${fmtRange(b)} ${b.categoryName}${b.note ? '｜' + b.note : ''}`
}

function hexToRgba(hex, alpha) {
  const h = String(hex || '').replace('#', '')
  const full = h.length === 3 ? h.split('').map(c => c + c).join('') : h
  const num = parseInt(full, 16)
  if (full.length !== 6 || Number.isNaN(num)) return `rgba(64, 158, 255, ${alpha})`
  return `rgba(${(num >> 16) & 255}, ${(num >> 8) & 255}, ${num & 255}, ${alpha})`
}

function blockStyle(b) {
  const color = b.categoryColor || '#409EFF'
  return {
    top: `${px(startMinutes(b))}px`,
    height: `${blockHeight(b)}px`,
    background: hexToRgba(color, 0.2),
    borderLeftColor: color
  }
}

/** 点击空白处：按位置换算时间（5 分钟对齐），默认 30 分钟 */
function onBlankClick(e) {
  const rect = e.currentTarget.getBoundingClientRect()
  const y = Math.min(Math.max(e.clientY - rect.top, 0), TOTAL_HEIGHT - 1)
  let start = Math.floor(((y / HOUR_HEIGHT) * 60) / SNAP_MINUTES) * SNAP_MINUTES
  start = Math.min(start, 1435)
  let end = Math.min(start + DEFAULT_DURATION, 1439)
  if (end <= start) end = start + 4
  emit('pick-slot', { start: fmtMinutes(start), end: fmtMinutes(end) })
}

function scrollTo(top) {
  if (!wrapRef.value) return
  const max = wrapRef.value.scrollHeight - wrapRef.value.clientHeight
  wrapRef.value.scrollTop = Math.max(0, Math.min(top, max))
}

/** 初始展示顶部；若当前日期则让当前时间线落在可视区中上部 */
function defaultScrollTop() {
  if (isToday.value) {
    // 当前时间线出现在视口中上部（约 1/3 位置）
    const desiredVisibleTop = nowTop.value - Math.round(wrapRef.value?.clientHeight * 0.33 || 160)
    return Math.max(0, desiredVisibleTop)
  }
  return 0
}

onMounted(() => {
  // 等布局完成后再滚动，避免 scrollHeight/clientHeight 还没算出来
  requestAnimationFrame(() => {
    scrollTo(defaultScrollTop())
  })
  timer = setInterval(() => {
    now.value = new Date()
  }, 60 * 1000)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
})

/** 首次拿到记录时滚动到第一条，之后不再打扰用户 */
watch(
  () => props.blocks,
  list => {
    if (autoScrolled || !list || !list.length) return
    autoScrolled = true
    requestAnimationFrame(() => {
      scrollTo(Math.max(0, px(startMinutes(list[0])) - 40))
    })
  }
)

/** 切换日期时回到默认位置 */
watch(
  () => props.date,
  () => {
    autoScrolled = false
    requestAnimationFrame(() => {
      scrollTo(defaultScrollTop())
    })
  }
)
</script>

<style scoped>
.axis-wrap {
  max-height: 520px;
  overflow-y: auto;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  background: #fff;
}

.axis {
  position: relative;
  min-width: 320px;
  cursor: crosshair;
}

.axis::before {
  content: '';
  position: absolute;
  left: 55px;
  top: 0;
  bottom: 0;
  width: 1px;
  background: #dcdfe6;
}

.hour-line {
  position: absolute;
  left: 55px;
  right: 0;
  height: 1px;
  background: #ebeef5;
}

.half-line {
  position: absolute;
  left: 55px;
  right: 0;
  height: 1px;
  background: #f5f7fa;
}

.hour-label {
  position: absolute;
  left: 0;
  width: 48px;
  font-size: 12px;
  color: #909399;
  text-align: right;
  transform: translateY(-50%);
}

.now-line {
  position: absolute;
  left: 55px;
  right: 0;
  height: 2px;
  background: #f56c6c;
  pointer-events: none;
  z-index: 3;
}

.now-label {
  position: absolute;
  right: 4px;
  top: -9px;
  font-size: 11px;
  color: #f56c6c;
  background: #fff;
  padding: 0 2px;
}

.block {
  position: absolute;
  left: 59px;
  right: 8px;
  border-left: 3px solid #409eff;
  border-radius: 4px;
  padding: 2px 6px;
  box-sizing: border-box;
  font-size: 12px;
  color: #303133;
  overflow: hidden;
  cursor: pointer;
  z-index: 2;
  transition: filter 0.15s;
}

.block:hover {
  filter: brightness(0.94);
}

.block-text {
  display: block;
  line-height: 16px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
