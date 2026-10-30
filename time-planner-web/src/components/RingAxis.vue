<template>
  <div ref="wrapRef" class="ring-wrap">
    <div class="ring-container">
      <!-- 圆环主体 + 刻度 + 时间块 -->
      <svg
        :width="svgSize"
        :height="svgSize"
        :viewBox="`0 0 ${svgSize} ${svgSize}`"
        class="ring-svg"
        @click="onBlankClick"
      >
        <!-- 圆环底层（灰色底盘）：点击空白区的透明 target 在其上 -->
        <circle :cx="cx" :cy="cy" :r="outerR" :fill="'transparent'" />
        <circle :cx="cx" :cy="cy" :r="outerR" :fill="'#f5f7fa'" />
        <circle :cx="cx" :cy="cy" :r="innerR" :fill="'#ffffff'" />

        <!-- 小时刻度 -->
        <g v-for="h in 24" :key="'tick-' + h">
          <!-- 24 根辐射线 -->
          <line
            :x1="tickStart(h - 1)"
            :y1="tickStartY(h - 1)"
            :x2="tickEnd(h - 1)"
            :y2="tickEndY(h - 1)"
            :stroke="isKeyHour(h - 1) ? '#606266' : '#dcdfe6'"
            :stroke-width="isKeyHour(h - 1) ? 2 : 1"
          />
          <!-- 关键时点数字标签 -->
          <text
            v-if="isKeyHour(h - 1)"
            :x="labelX(h - 1)"
            :y="labelY(h - 1)"
            class="tick-label"
          >{{ pad(h - 1) }}</text>
        </g>

        <!-- 时间块（按分类颜色填充圆环段） -->
        <path
          v-for="b in blocks"
          :key="'seg-' + b.id"
          :d="segmentPath(b)"
          :fill="hexToRgba(b.categoryColor, 0.9)"
          class="block-segment"
          :title="blockTitle(b)"
          @click.stop="emit('edit-block', b)"
        />

        <!-- 当前时间标记（仅今日显示） -->
        <g v-if="isToday">
          <circle :cx="nowX" :cy="nowY" r="5" fill="#f56c6c" />
          <line
            :x1="nowX"
            :y1="nowY"
            :x2="nowX + (nowX - cx) * 0.15"
            :y2="nowY + (nowY - cy) * 0.15"
            stroke="#f56c6c"
            stroke-width="2"
          />
        </g>
      </svg>

      <!-- 圆环中心占位（后续填统计） -->
      <div class="ring-center">
        <div class="center-label">{{ fmtDate }}</div>
        <div class="center-hint">点击圆环空白处快速录入</div>
        <div class="center-hint">点击色块编辑</div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

const props = defineProps({
  date: { type: String, required: true },
  blocks: { type: Array, default: () => [] }
})
const emit = defineEmits(['pick-slot', 'edit-block'])

const svgSize = 480
const cx = svgSize / 2
const cy = svgSize / 2
const outerR = 205
const innerR = 175
const DEFAULT_DURATION = 30
const SNAP_MINUTES = 5

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

const wrapRef = ref(null)
const now = ref(new Date())
let timer = null

const isToday = computed(() => props.date === todayStr())
const fmtDate = computed(() => props.date)

const nowMinutes = computed(() => now.value.getHours() * 60 + now.value.getMinutes())
const nowAngleRad = computed(() => minutesToAngle(nowMinutes.value))
const nowX = computed(() => cx + outerR * Math.cos(nowAngleRad.value))
const nowY = computed(() => cy + outerR * Math.sin(nowAngleRad.value))

function isKeyHour(h) {
  return h === 0 || h === 6 || h === 12 || h === 18
}

/** 分钟 → SVG 坐标的角度（弧度）：0:00 在顶部，顺时针 */
function minutesToAngle(minutes) {
  // 0:00 = -90° = top
  const deg = minutes * 0.25 - 90
  return (deg * Math.PI) / 180
}

function polarX(angle, r) { return cx + r * Math.cos(angle) }
function polarY(angle, r) { return cy + r * Math.sin(angle) }

/** 小时刻度起点（内环边）与终点（外环边或更外） */
function tickStart(h) { return polarX(minutesToAngle(h * 60), innerR) }
function tickStartY(h) { return polarY(minutesToAngle(h * 60), innerR) }
function tickEnd(h) { return polarX(minutesToAngle(h * 60), outerR + (isKeyHour(h) ? 6 : 3)) }
function tickEndY(h) { return polarY(minutesToAngle(h * 60), outerR + (isKeyHour(h) ? 6 : 3)) }
function labelX(h) { return polarX(minutesToAngle(h * 60), outerR + 22) }
function labelY(h) { return polarY(minutesToAngle(h * 60), outerR + 22) + 4 }

/** 时间块起止分钟 */
function timePart(dt) { return String(dt || '').replace('T', ' ').substring(11, 16) }
function datePart(dt) { return String(dt || '').substring(0, 10) }
function minutesOf(dt) {
  const [h, m] = timePart(dt).split(':').map(Number)
  return (h || 0) * 60 + (m || 0)
}
function startMin(b) { return minutesOf(b.startTime) }
function endMin(b) {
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
  return `${timePart(b.startTime)}-${fmtMinutes(endMin(b))}`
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

/** 圆环段 SVG path：外弧顺时针 + 内弧逆时针闭合 */
function segmentPath(b) {
  const s = startMin(b)
  const e = endMin(b)
  const sweep = e - s
  if (sweep <= 0) return ''
  const largeArc = sweep > 720 ? 1 : 0 // >12 小时用大弧
  const startAngle = minutesToAngle(s)
  const endAngle = minutesToAngle(e)

  const ox1 = polarX(startAngle, outerR)
  const oy1 = polarY(startAngle, outerR)
  const ox2 = polarX(endAngle, outerR)
  const oy2 = polarY(endAngle, outerR)
  const ix1 = polarX(startAngle, innerR)
  const iy1 = polarY(startAngle, innerR)
  const ix2 = polarX(endAngle, innerR)
  const iy2 = polarY(endAngle, innerR)

  return [
    `M ${ox1.toFixed(2)} ${oy1.toFixed(2)}`,
    `A ${outerR} ${outerR} 0 ${largeArc} 1 ${ox2.toFixed(2)} ${oy2.toFixed(2)}`,
    `L ${ix2.toFixed(2)} ${iy2.toFixed(2)}`,
    `A ${innerR} ${innerR} 0 ${largeArc} 0 ${ix1.toFixed(2)} ${iy1.toFixed(2)}`,
    'Z'
  ].join(' ')
}

/** 点击圆环空白：角度 → 分钟（5 分钟对齐，默认 30 分钟） */
function onBlankClick(e) {
  const svg = e.currentTarget
  const rect = svg.getBoundingClientRect()
  const scaleX = svgSize / rect.width
  const scaleY = svgSize / rect.height
  const dx = (e.clientX - rect.left) * scaleX - cx
  const dy = (e.clientY - rect.top) * scaleY - cy
  const angleRad = Math.atan2(dy, dx)
  const angleDeg = (angleRad * 180) / Math.PI
  let minutes = (angleDeg + 90) / 0.25
  while (minutes < 0) minutes += 1440
  while (minutes >= 1440) minutes -= 1440
  let start = Math.floor(minutes / SNAP_MINUTES) * SNAP_MINUTES
  let end = Math.min(start + DEFAULT_DURATION, 1439)
  if (end <= start) end = start + 4
  emit('pick-slot', { start: fmtMinutes(start), end: fmtMinutes(end) })
}

onMounted(() => {
  timer = setInterval(() => { now.value = new Date() }, 60 * 1000)
})
onUnmounted(() => { if (timer) clearInterval(timer) })

/** 当前时间每分钟刷新是 ref，watch 已触发 SVG 重绘，这里只需要处理日期切换时的滚动/状态 */
watch(() => props.date, () => { /* no scroll needed for ring */ })
</script>

<style scoped>
.ring-wrap {
  display: flex;
  justify-content: center;
  padding: 12px 0;
}

.ring-container {
  position: relative;
  width: 480px;
  height: 480px;
}

.ring-svg {
  display: block;
}

.tick-label {
  font-size: 11px;
  fill: #606266;
  text-anchor: middle;
  dominant-baseline: central;
}

.block-segment {
  cursor: pointer;
  transition: filter 0.15s;
}
.block-segment:hover {
  filter: brightness(0.9);
}

.ring-center {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  text-align: center;
  pointer-events: none;
  width: 160px;
}

.center-label {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 10px;
}

.center-hint {
  font-size: 12px;
  color: #909399;
  line-height: 1.8;
}
</style>
