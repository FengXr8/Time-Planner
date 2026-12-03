<template>
  <section class="sg-card card week-cal">
    <h3 class="sg-card-title">本周迷你日历</h3>
    <div class="grid">
      <button
        v-for="c in cells"
        :key="c.date"
        type="button"
        class="cell"
        :class="{ selected: c.date === current, today: c.date === today && c.date !== current }"
        @click="$emit('select', c.date)"
      >
        <span class="wd">{{ c.weekday }}</span>
        <span class="num">{{ c.num }}</span>
        <MiniFlower :state="flowerState(c.date)" />
        <SgIcon v-if="c.date === current" name="star" :size="13" class="star-sticker" />
      </button>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import SgIcon from '../../components/sg/SgIcon.vue'
import MiniFlower from './MiniFlower.vue'
import { fmtDate, todayStr } from './calendarUtils'

const props = defineProps({
  /** DailyStatsVO.history：截至所选日期近 7 天，升序 */
  history: { type: Array, default: () => [] },
  /** 当前选中日期 yyyy-MM-dd */
  current: { type: String, default: '' }
})

defineEmits(['select'])

const WEEKDAYS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
const today = todayStr()

const historyMap = computed(() => {
  const m = new Map()
  props.history.forEach(d => d && d.date && m.set(d.date, d))
  return m
})

/** 所选日期所在自然周（周一 ~ 周日） */
const cells = computed(() => {
  const base = props.current ? new Date(`${props.current}T00:00:00`) : new Date()
  const offset = (base.getDay() + 6) % 7 // 距周一的天数
  const mon = new Date(base)
  mon.setDate(base.getDate() - offset)
  const out = []
  for (let i = 0; i < 7; i++) {
    const d = new Date(mon)
    d.setDate(mon.getDate() + i)
    out.push({ date: fmtDate(d), num: d.getDate(), weekday: WEEKDAYS[i] })
  }
  return out
})

function flowerState(dateStr) {
  const item = historyMap.value.get(dateStr)
  if (!item) return 'none'
  return item.success ? 'done' : 'partial'
}
</script>

<style scoped>
.week-cal {
  padding: 18px;
}
.grid {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 6px;
}
.cell {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 10px 2px 8px;
  border: 1.5px solid transparent;
  border-radius: var(--sg-radius);
  background: rgba(255, 255, 255, 0.45);
  cursor: pointer;
  font: inherit;
  transition: background 0.15s ease, border-color 0.15s ease, transform 0.15s ease;
}
.cell:hover {
  background: rgba(243, 167, 163, 0.14);
  border-color: rgba(243, 167, 163, 0.4);
  transform: translateY(-1px);
}
.cell.selected {
  background: rgba(243, 167, 163, 0.12);
  border-color: rgba(232, 141, 136, 0.45);
}
.wd {
  font-size: 11.5px;
  color: var(--sg-brown-3);
}
.num {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  font-family: var(--sg-font-round);
  font-size: 13px;
  font-weight: 700;
  color: var(--sg-brown);
}
.cell.today .num {
  border: 1.5px solid var(--sg-coral-deep);
  color: var(--sg-coral-deep);
}
.cell.selected .num {
  background: var(--sg-coral-deep);
  color: #fff;
  box-shadow: 0 3px 10px rgba(232, 141, 136, 0.35);
}
.star-sticker {
  position: absolute;
  top: 3px;
  right: 4px;
  color: var(--sg-tangerine-deep);
  filter: drop-shadow(0 1px 1px rgba(233, 171, 85, 0.4));
}
</style>
