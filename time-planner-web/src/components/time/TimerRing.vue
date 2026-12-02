<template>
  <div class="timer-ring">
    <svg viewBox="0 0 240 240" role="img" aria-label="本次计时进度环">
      <!-- 环外细刻度：每分钟一格，每 5 分钟加长 -->
      <line
        v-for="t in 60"
        :key="'tick-' + t"
        :x1="tickInner(t - 1)"
        :y1="tickInnerY(t - 1)"
        :x2="tickOuter(t - 1)"
        :y2="tickOuterY(t - 1)"
        :class="(t - 1) % 5 === 0 ? 'tick major' : 'tick'"
      />

      <!-- 12 段底环（未走过的段） -->
      <path v-for="s in segments" :key="'bg-' + s.i" :d="s.path" class="seg-bg" />

      <!-- 12 段进度（每段 5 分钟，满 60 分钟走完一圈） -->
      <path
        v-for="s in segments"
        v-show="s.fill > 0.001"
        :key="'fg-' + s.i"
        :d="s.path"
        pathLength="100"
        :stroke-dasharray="`${(s.fill * 100).toFixed(2)} 100`"
        :stroke="s.color"
        class="seg-fg"
      />
    </svg>

    <div class="ring-center">
      <div class="ring-time">{{ timeText }}</div>
      <slot name="label" />
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  elapsedMs: { type: Number, default: 0 },
  running: { type: Boolean, default: false }
})

const CX = 120
const CY = 120
const R = 86
const GAP_DEG = 2.4
const COLORS = ['var(--sg-coral)', 'var(--sg-tangerine)', 'var(--sg-mint)', 'var(--sg-sky)', 'var(--sg-lavender)']

const pad = n => String(n).padStart(2, '0')

/** 当前这一圈内走过的分钟（0~60），满整圈时按 60 显示 */
const withinMinutes = computed(() => {
  if (props.elapsedMs <= 0) return 0
  const within = props.elapsedMs / 60000 % 60
  return within < 0.0005 ? 60 : within
})

function arcPath(a0Deg, a1Deg, r) {
  const a0 = (a0Deg * Math.PI) / 180
  const a1 = (a1Deg * Math.PI) / 180
  const x0 = CX + r * Math.cos(a0)
  const y0 = CY + r * Math.sin(a0)
  const x1 = CX + r * Math.cos(a1)
  const y1 = CY + r * Math.sin(a1)
  return `M ${x0.toFixed(2)} ${y0.toFixed(2)} A ${r} ${r} 0 0 1 ${x1.toFixed(2)} ${y1.toFixed(2)}`
}

const segments = computed(() =>
  Array.from({ length: 12 }, (_, i) => {
    const a0 = -90 + i * 30 + GAP_DEG / 2
    const a1 = -90 + (i + 1) * 30 - GAP_DEG / 2
    const fill = Math.min(Math.max((withinMinutes.value - i * 5) / 5, 0), 1)
    return { i, path: arcPath(a0, a1, R), fill, color: COLORS[i % COLORS.length] }
  })
)

function tickAngle(i) {
  return ((i * 6 - 90) * Math.PI) / 180
}
function tickInner(i) { return CX + 104 * Math.cos(tickAngle(i)) }
function tickInnerY(i) { return CY + 104 * Math.sin(tickAngle(i)) }
function tickOuter(i) {
  return CX + (i % 5 === 0 ? 113 : 110) * Math.cos(tickAngle(i))
}
function tickOuterY(i) {
  return CY + (i % 5 === 0 ? 113 : 110) * Math.sin(tickAngle(i))
}

const timeText = computed(() => {
  const total = Math.floor(props.elapsedMs / 1000)
  const h = Math.floor(total / 3600)
  const m = Math.floor((total % 3600) / 60)
  const s = total % 60
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`
})
</script>

<style scoped>
.timer-ring {
  position: relative;
  width: 100%;
  max-width: 264px;
  margin: 0 auto;
}

.timer-ring svg {
  display: block;
  width: 100%;
  height: auto;
}

.seg-bg {
  fill: none;
  stroke: var(--sg-line);
  stroke-width: 18;
  stroke-linecap: butt;
}

.seg-fg {
  fill: none;
  stroke-width: 18;
  stroke-linecap: round;
  transition: stroke-dasharray 0.25s linear;
}

.tick {
  stroke: rgba(91, 70, 54, 0.14);
  stroke-width: 1;
  stroke-linecap: round;
}

.tick.major {
  stroke: rgba(91, 70, 54, 0.3);
  stroke-width: 1.4;
}

.ring-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  pointer-events: none;
}

.ring-time {
  font-family: var(--sg-font-round);
  font-size: 44px;
  font-weight: 700;
  line-height: 1.05;
  color: var(--sg-brown);
  font-variant-numeric: tabular-nums;
}
</style>
