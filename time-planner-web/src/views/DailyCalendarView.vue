<template>
  <div class="cal-page">
    <!-- 通栏标题 -->
    <header class="page-head">
      <span class="head-icon"><SgIcon name="calendar-check" :size="24" :stroke-width="2.2" /></span>
      <div class="head-text">
        <h1>打卡热力日历</h1>
        <p>把每一天的小小坚持，收集成闪闪发光的日子。</p>
      </div>
    </header>

    <!-- 月份切换 -->
    <div class="month-row">
      <button type="button" class="nav-btn" aria-label="上个月" @click="changeMonth(-1)">
        <SgIcon name="chevron-left" :size="18" />
      </button>
      <div class="month-label-box">
        <span class="month-text">{{ monthLabel }}</span>
        <SgIcon name="chevron-down" :size="13" class="month-caret" />
        <div class="month-picker-slot">
          <el-date-picker
            v-model="month"
            type="month"
            value-format="YYYY-MM"
            :clearable="false"
            :editable="false"
            popper-class="sg-date-popper"
          />
        </div>
      </div>
      <button type="button" class="nav-btn" aria-label="下个月" @click="changeMonth(1)">
        <SgIcon name="chevron-right" :size="18" />
      </button>
    </div>

    <!-- 热力图例 -->
    <div class="legend">
      <span v-for="l in LEGEND" :key="l.level" class="legend-item">
        <i class="legend-block" :class="'lv' + l.level" />{{ l.text }}
      </span>
    </div>

    <div class="layout">
      <!-- 左：热力月历 -->
      <section class="sg-card card cal-card" v-loading="loading" element-loading-background="rgba(247, 239, 226, 0.5)">
        <div class="week-head">
          <span v-for="w in WEEK_HEAD" :key="w">{{ w }}</span>
        </div>
        <div class="cells">
          <div v-for="c in cells" :key="c.date" class="cell-wrap">
            <button
              v-if="c.inMonth"
              type="button"
              class="day-cell"
              :class="[
                levelClass(c.date),
                {
                  today: c.date === today,
                  selected: c.date === selectedDate,
                  scheduled: c.date > today
                }
              ]"
              @click="pickDate(c.date)"
            >
              <span class="day-num">{{ c.num }}</span>
              <svg
                v-if="hasFlower(c.date)"
                class="day-flower"
                :style="flowerStyle(c.date)"
                viewBox="0 0 20 20"
                aria-hidden="true"
              >
                <g fill="currentColor">
                  <circle cx="10" cy="6.4" r="2.9" />
                  <circle cx="13.4" cy="8.9" r="2.9" />
                  <circle cx="12.1" cy="12.9" r="2.9" />
                  <circle cx="7.9" cy="12.9" r="2.9" />
                  <circle cx="6.6" cy="8.9" r="2.9" />
                </g>
                <circle cx="10" cy="10" r="1.7" fill="#fbe7b0" />
              </svg>
            </button>
            <span v-else class="day-cell outside">{{ c.num }}</span>
          </div>
        </div>
      </section>

      <!-- 右：统计卡 + 当日详情 -->
      <aside class="side">
        <div class="stat-row">
          <div class="sg-card stat-card pink">
            <p class="stat-head"><SgIcon name="calendar-check" :size="16" /><span>本月打卡</span></p>
            <p class="stat-num">{{ summary.checkinDays }}<em>天</em></p>
          </div>
          <div class="sg-card stat-card blue">
            <p class="stat-head"><SgIcon name="flower" :size="16" /><span>最长连续</span></p>
            <p class="stat-num">{{ summary.longestStreak }}<em>天</em></p>
          </div>
          <div class="sg-card stat-card yellow">
            <p class="stat-head"><SgIcon name="sunflower" :size="16" /><span>累计时长</span></p>
            <p class="stat-num">{{ hoursText }}<em>小时</em></p>
          </div>
        </div>

        <section class="sg-card card detail-card" v-loading="detailLoading" element-loading-background="rgba(247, 239, 226, 0.4)">
          <div class="detail-head">
            <div class="detail-date">
              <SgIcon name="calendar" :size="18" />
              <span>{{ selectedDateLabel }}</span>
            </div>
            <span v-if="selectedDone > 0" class="done-tag">已打卡</span>
          </div>

          <!-- 插画素材占位：后续替换为水彩插画图片 -->
          <div class="detail-cover" aria-hidden="true">
            <svg viewBox="0 0 220 74">
              <path d="M14 58c26-6 34-26 58-30s38 12 58 2 34-18 76-16" fill="none" stroke="#cfe6d6" stroke-width="2" stroke-linecap="round" />
              <g fill="#f8d9d5">
                <circle cx="74" cy="30" r="5" /><circle cx="82" cy="34" r="5" /><circle cx="79" cy="42" r="5" /><circle cx="69" cy="42" r="5" /><circle cx="66" cy="34" r="5" />
              </g>
              <circle cx="74" cy="36" r="3" fill="#f6c98c" />
              <g fill="#cfe6d6">
                <circle cx="152" cy="26" r="4" /><circle cx="159" cy="29" r="4" /><circle cx="157" cy="35" r="4" /><circle cx="148" cy="35" r="4" /><circle cx="146" cy="29" r="4" />
              </g>
              <circle cx="152" cy="30.5" r="2.4" fill="#f6c98c" />
            </svg>
            <span class="cover-tip">插画素材占位</span>
          </div>

          <div v-if="detailTasks.length" class="task-list">
            <div
              v-for="t in detailTasks"
              :key="t.id"
              class="task-row"
              :class="{ skipped: t.status === 'SKIPPED' }"
            >
              <span class="tick" :class="{ on: t.status === 'DONE' }">
                <SgIcon v-if="t.status === 'DONE'" name="check" :size="13" :stroke-width="2.6" />
              </span>
              <span class="task-title">{{ t.title }}</span>
              <span class="task-dur">{{ fmtDuration(t.estMinutes) }}</span>
            </div>
          </div>
          <div v-else class="sg-empty">
            <SgIcon name="list" :size="34" :stroke-width="1.4" />
            <span>这一天还没有任务</span>
          </div>
        </section>
      </aside>
    </div>

    <!-- 底部连续打卡横幅 -->
    <section class="sg-card card streak-banner">
      <div class="banner-flowers">
        <span v-for="i in 7" :key="i" class="banner-flower"><MiniFlower state="done" /></span>
      </div>
      <p class="banner-text">连续打卡 <b>{{ currentStreak }}</b> 天</p>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { getCheckinSummary, getDailyStats, listDailyTasks } from '../api/dailyTask'
import SgIcon from '../components/sg/SgIcon.vue'
import MiniFlower from './daily/MiniFlower.vue'
import { buildMonthCells, pad, todayStr } from './daily/calendarUtils'

const WEEK_HEAD = ['一', '二', '三', '四', '五', '六', '日']
const WEEK_TEXT = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const LEGEND = [
  { level: 0, text: '未打卡' },
  { level: 1, text: '少量' },
  { level: 2, text: '一般' },
  { level: 3, text: '很棒' }
]
const FLOWER_COLORS = ['#f3a7a3', '#f8cdbc', '#cdbfe6', '#f6c98c']
const CORNERS = [
  { top: '3px', left: '3px' },
  { top: '3px', right: '3px' },
  { bottom: '3px', right: '3px' },
  { bottom: '3px', left: '3px' }
]
const EMPTY = { days: [], summary: { checkinDays: 0, longestStreak: 0, totalMinutes: 0 } }

const today = todayStr()
const month = ref(today.slice(0, 7))
const selectedDate = ref(today)
const summaryData = ref(EMPTY)
const detailTasks = ref([])
const loading = ref(false)
const detailLoading = ref(false)
const currentStreak = ref(0)

/** 月数据内存缓存：同月往返不重复请求 */
const cache = {}

const cells = computed(() => buildMonthCells(month.value))
const summary = computed(() => summaryData.value.summary || EMPTY.summary)
const heatMap = computed(() => new Map((summaryData.value.days || []).map(d => [String(d.date), d])))

const monthLabel = computed(() => `${month.value.slice(0, 4)} 年 ${Number(month.value.slice(5, 7))} 月`)

const selectedDone = computed(() => detailTasks.value.filter(t => t.status === 'DONE').length)

const selectedDateLabel = computed(() => {
  const d = new Date(`${selectedDate.value}T00:00:00`)
  return `${d.getMonth() + 1}月${d.getDate()}日 ${WEEK_TEXT[d.getDay()]}`
})

const hoursText = computed(() => {
  const h = (Number(summary.value.totalMinutes) || 0) / 60
  if (!h) return '0'
  return Number.isInteger(h) ? String(h) : h.toFixed(1)
})

const fmtDuration = minutes => {
  const v = Number(minutes) || 0
  if (v >= 60) {
    const h = v / 60
    return `${Number.isInteger(h) ? h : h.toFixed(1)} 小时`
  }
  return `${v} 分钟`
}

const levelClass = date => `lv${heatMap.value.get(date)?.level ?? 0}`

const hasFlower = date => (heatMap.value.get(date)?.level ?? 0) > 0

/** 按日期生成稳定 seed：小花贴纸位置 / 角度 / 颜色同一天始终一致 */
function seedOf(date) {
  let h = 0
  for (const ch of String(date)) h = (h * 31 + ch.charCodeAt(0)) % 9973
  return h
}

function flowerStyle(date) {
  const h = seedOf(date)
  return {
    ...CORNERS[h % CORNERS.length],
    color: FLOWER_COLORS[h % FLOWER_COLORS.length],
    transform: `rotate(${(h % 44) - 22}deg)`
  }
}

// ---------- 数据加载 ----------
async function loadMonth() {
  const m = month.value
  if (cache[m]) {
    summaryData.value = cache[m]
    return
  }
  loading.value = true
  try {
    const data = await getCheckinSummary(m)
    cache[m] = data || EMPTY
    if (m === month.value) summaryData.value = cache[m]
  } catch {
    // 拦截器已提示，保留原数据
  } finally {
    if (m === month.value) loading.value = false
  }
}

let detailSeq = 0
async function loadDetail() {
  const seq = ++detailSeq
  detailLoading.value = true
  try {
    const rows = await listDailyTasks(selectedDate.value)
    if (seq !== detailSeq) return
    detailTasks.value = rows || []
  } catch {
    if (seq === detailSeq) detailTasks.value = []
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

async function loadStreak() {
  try {
    const stat = await getDailyStats(today)
    currentStreak.value = stat?.currentStreak || 0
  } catch {
    currentStreak.value = 0
  }
}

function changeMonth(delta) {
  const y = Number(month.value.slice(0, 4))
  const m = Number(month.value.slice(5, 7))
  const d = new Date(y, m - 1 + delta, 1)
  month.value = `${d.getFullYear()}-${pad(d.getMonth() + 1)}`
}

function pickDate(date) {
  if (date === selectedDate.value) return
  selectedDate.value = date
  loadDetail()
}

watch(month, loadMonth)
onMounted(() => {
  loadMonth()
  loadDetail()
  loadStreak()
})
</script>

<style scoped>
.cal-page {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1400px;
  padding-bottom: 20px;
  font-family: var(--sg-font);
  color: var(--sg-brown);
}

/* ---------- 标题 ---------- */
.page-head {
  display: flex;
  align-items: center;
  gap: 14px;
}
.head-icon {
  display: grid;
  place-items: center;
  width: 46px;
  height: 46px;
  flex-shrink: 0;
  color: #fff;
  background: var(--sg-coral-deep);
  border-radius: 50%;
  box-shadow: 0 4px 12px rgba(232, 141, 136, 0.32);
}
.head-text h1 {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 26px;
  font-weight: 700;
  color: var(--sg-brown);
}
.head-text p {
  margin: 3px 0 0;
  font-size: 13px;
  color: var(--sg-brown-3);
}

/* ---------- 月份切换 ---------- */
.month-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.nav-btn {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border: 1.5px solid rgba(91, 70, 54, 0.16);
  border-radius: 50%;
  background: rgba(255, 251, 244, 0.78);
  color: var(--sg-brown-2);
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease, transform 0.15s ease;
}
.nav-btn:hover {
  background: rgba(243, 167, 163, 0.22);
  color: var(--sg-coral-deep);
  transform: translateY(-1px);
}
.month-label-box {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 14px;
  border: 1.5px solid rgba(91, 70, 54, 0.16);
  border-radius: 18px;
  background: rgba(255, 251, 244, 0.78);
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.month-label-box:hover {
  border-color: rgba(232, 141, 136, 0.55);
  background: rgba(255, 251, 244, 0.92);
}
.month-text {
  font-family: var(--sg-font-round);
  font-size: 18px;
  font-weight: 700;
  color: var(--sg-brown);
}
.month-caret {
  color: #b08a6b;
}
/* 透明日期选择器铺满月份胶囊：点击任意位置打开月份面板 */
.month-picker-slot {
  position: absolute;
  inset: 0;
  overflow: hidden;
  opacity: 0;
  cursor: pointer;
}
.month-picker-slot :deep(.el-input__wrapper),
.month-picker-slot :deep(.el-input__inner) {
  width: 100%;
  height: 100%;
  cursor: pointer;
}

/* ---------- 图例 ---------- */
.legend {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
  padding-left: 2px;
}
.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--sg-brown-3);
}
.legend-block {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: 6px;
}
.legend-block.lv0,
.lv0 {
  background: #fdf6ea;
}
.legend-block.lv1,
.lv1 {
  background: var(--sg-mint);
}
.legend-block.lv2,
.lv2 {
  background: var(--sg-sky);
}
.legend-block.lv3,
.lv3 {
  background: var(--sg-coral);
}

/* ---------- 两栏 ---------- */
.layout {
  display: grid;
  grid-template-columns: 1.45fr 1fr;
  gap: 16px;
  align-items: start;
}
.card {
  padding: 18px;
}
.side {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

/* ---------- 热力月历 ---------- */
.week-head {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 8px;
  max-width: 480px;
  margin: 0 auto 10px;
}
.week-head span {
  text-align: center;
  font-size: 12px;
  font-weight: 600;
  color: var(--sg-brown-3);
}
.cells {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 10px 8px;
  max-width: 480px;
  margin: 0 auto;
}
.cell-wrap {
  display: flex;
  align-items: center;
  justify-content: center;
}
.day-cell {
  position: relative;
  display: grid;
  place-items: center;
  width: 100%;
  max-width: 52px;
  aspect-ratio: 1;
  padding: 0;
  border: none;
  border-radius: 18px;
  font-family: var(--sg-font-round);
  font-size: 14px;
  font-weight: 700;
  color: var(--sg-brown-2);
  cursor: pointer;
  transition: transform 0.15s ease, box-shadow 0.15s ease;
}
.day-cell:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 10px rgba(120, 90, 60, 0.14);
}
.day-cell.lv0 {
  background: #fdf6ea;
}
.day-cell.lv1 {
  background: var(--sg-mint);
  color: #4b7a5e;
}
.day-cell.lv2 {
  background: var(--sg-sky);
  color: #476f8d;
}
.day-cell.lv3 {
  background: var(--sg-coral);
  color: #fff;
}
.day-cell.today {
  outline: 2px solid var(--sg-coral-deep);
  outline-offset: 2px;
}
.day-cell.scheduled {
  background: rgba(255, 251, 244, 0.55);
  border: 1px dashed rgba(232, 141, 136, 0.32);
  color: #b8a794;
}
.day-cell.selected {
  background: #d9625d;
  color: #fff;
  box-shadow:
    inset 0 0 0 2px rgba(255, 255, 255, 0.42),
    0 6px 16px rgba(178, 66, 61, 0.42);
  outline: none;
  transform: translateY(-1px) scale(1.06);
}
.day-cell.outside {
  background: rgba(91, 70, 54, 0.045);
  color: #d3c6b8;
  cursor: default;
  font-size: 13px;
  font-weight: 600;
}
.day-flower {
  position: absolute;
  width: 13px;
  height: 13px;
  pointer-events: none;
  opacity: 0.95;
}

/* ---------- 统计卡 ---------- */
.stat-row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}
.stat-card {
  position: relative;
  padding: 12px 14px 14px;
  overflow: hidden;
}
.stat-head {
  display: flex;
  align-items: center;
  gap: 5px;
  margin: 0 0 4px;
  font-size: 11.5px;
  color: var(--sg-brown-3);
  white-space: nowrap;
}
.stat-head :deep(svg) {
  flex-shrink: 0;
}
.stat-card.pink .stat-head :deep(svg) {
  color: var(--sg-coral-deep);
}
.stat-card.blue .stat-head :deep(svg) {
  color: var(--sg-sky-deep);
}
.stat-card.yellow .stat-head :deep(svg) {
  color: var(--sg-tangerine-deep);
}
.stat-num {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
  white-space: nowrap;
}
.stat-card.pink .stat-num {
  color: var(--sg-coral-deep);
}
.stat-card.blue .stat-num {
  color: var(--sg-sky-deep);
}
.stat-card.yellow .stat-num {
  color: var(--sg-tangerine-deep);
}
.stat-num em {
  margin-left: 2px;
  font-style: normal;
  font-size: 11px;
  font-weight: 600;
  color: var(--sg-brown-3);
}

/* ---------- 当日详情 ---------- */
.detail-card {
  min-height: 260px;
}
.detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.detail-date {
  display: flex;
  align-items: center;
  gap: 7px;
  font-family: var(--sg-font-round);
  font-size: 16px;
  font-weight: 700;
  color: var(--sg-brown);
}
.detail-date :deep(svg) {
  color: #b08a6b;
}
.done-tag {
  padding: 3px 12px;
  border-radius: 999px;
  background: var(--sg-coral-deep);
  color: #fff;
  font-size: 11.5px;
  font-weight: 700;
  letter-spacing: 0.5px;
  box-shadow: 0 3px 8px rgba(232, 141, 136, 0.3);
}
.detail-cover {
  position: relative;
  display: grid;
  place-items: center;
  height: 96px;
  margin: 12px 0 14px;
  border: 1.5px dashed rgba(91, 70, 54, 0.14);
  border-radius: 18px;
  background:
    radial-gradient(120% 100% at 10% 100%, rgba(243, 167, 163, 0.2), transparent 58%),
    radial-gradient(110% 100% at 92% 0%, rgba(185, 223, 200, 0.24), transparent 60%),
    rgba(255, 251, 244, 0.6);
  overflow: hidden;
}
.detail-cover svg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  opacity: 0.75;
}
.cover-tip {
  position: relative;
  z-index: 1;
  font-size: 12px;
  color: var(--sg-brown-3);
  letter-spacing: 1px;
}

.task-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.task-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.5);
  border: 1.5px solid rgba(91, 70, 54, 0.08);
}
.tick {
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  flex-shrink: 0;
  border: 1.6px solid var(--sg-mint-deep);
  border-radius: 50%;
  color: #fff;
  background: transparent;
}
.tick.on {
  background: var(--sg-mint-deep);
  border-color: var(--sg-mint-deep);
}
.task-title {
  flex: 1;
  min-width: 0;
  font-size: 13.5px;
  color: var(--sg-brown);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.task-row.skipped .task-title {
  color: var(--sg-brown-3);
  text-decoration: line-through;
}
.task-dur {
  flex-shrink: 0;
  padding: 2px 10px;
  border-radius: 999px;
  background: rgba(246, 201, 140, 0.22);
  font-size: 11.5px;
  font-weight: 600;
  color: #a9803f;
}

/* ---------- 底部横幅 ---------- */
.streak-banner {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 18px;
  padding: 18px 20px;
  flex-wrap: wrap;
}
.banner-flowers {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 4px;
}
.banner-flowers::before {
  content: '';
  position: absolute;
  left: 6px;
  right: 6px;
  top: 50%;
  height: 2px;
  border-radius: 2px;
  background: rgba(243, 167, 163, 0.32);
}
.banner-flower {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: rgba(255, 251, 244, 0.9);
}
.banner-text {
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 15px;
  font-weight: 700;
  color: var(--sg-brown);
}
.banner-text b {
  margin: 0 2px;
  font-size: 26px;
  color: var(--sg-coral-deep);
}

/* ---------- 窄屏 ---------- */
@media (max-width: 1360px) {
  .layout {
    grid-template-columns: 1fr;
  }
}
</style>

<style>
/* 年月选择弹层：复用任务待办页的 sg-date-popper（奶油纸纹 + 珊瑚粉选中） */
.sg-date-popper.el-popper {
  padding: 0;
  background-color: rgba(255, 251, 244, 0.96);
  background-image: radial-gradient(circle at 18% 12%, rgba(243, 167, 163, 0.09), transparent 52%),
    radial-gradient(circle at 84% 88%, rgba(169, 207, 232, 0.09), transparent 55%);
  border: 1.5px solid rgba(91, 70, 54, 0.12);
  border-radius: 18px;
  box-shadow: 0 14px 34px rgba(120, 90, 60, 0.18);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  font-family: var(--sg-font);
}
.sg-date-popper .el-popper__arrow::before {
  background: rgba(255, 251, 244, 0.96);
  border: 1.5px solid rgba(91, 70, 54, 0.12);
}
.sg-date-popper .el-picker-panel {
  position: relative;
  overflow: hidden;
  border: none;
  border-radius: 18px;
  background: transparent;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}
/* 角落樱花贴纸（内联 SVG，不新增图片文件） */
.sg-date-popper .el-picker-panel::before,
.sg-date-popper .el-picker-panel::after {
  content: '';
  position: absolute;
  z-index: 0;
  pointer-events: none;
  background-repeat: no-repeat;
  background-size: contain;
}
.sg-date-popper .el-picker-panel::before {
  left: 6px;
  bottom: 6px;
  width: 24px;
  height: 24px;
  opacity: 0.35;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 40'%3E%3Cg fill='%23f3a7a3'%3E%3Ccircle cx='20' cy='11' r='5.6'/%3E%3Ccircle cx='28.5' cy='17' r='5.6'/%3E%3Ccircle cx='25.3' cy='27' r='5.6'/%3E%3Ccircle cx='14.7' cy='27' r='5.6'/%3E%3Ccircle cx='11.5' cy='17' r='5.6'/%3E%3C/g%3E%3Ccircle cx='20' cy='20' r='3.2' fill='%23f6c98c'/%3E%3C/svg%3E");
}
.sg-date-popper .el-picker-panel::after {
  right: 8px;
  top: 6px;
  width: 30px;
  height: 30px;
  opacity: 0.32;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 40'%3E%3Cpath d='M6 34c6-2 9-7 12-12' fill='none' stroke='%239cc9a8' stroke-width='1.6' stroke-linecap='round'/%3E%3Cg fill='%23f8cdbc'%3E%3Ccircle cx='26' cy='12' r='4.4'/%3E%3Ccircle cx='32' cy='16.5' r='4.4'/%3E%3Ccircle cx='30' cy='23.5' r='4.4'/%3E%3Ccircle cx='22' cy='23.5' r='4.4'/%3E%3Ccircle cx='20' cy='16.5' r='4.4'/%3E%3C/g%3E%3Ccircle cx='26' cy='18' r='2.6' fill='%23f3a7a3'/%3E%3C/svg%3E");
}
.sg-date-popper .el-picker-panel__body {
  position: relative;
  z-index: 1;
  padding: 2px 10px 10px;
}
.sg-date-popper .el-date-picker__header {
  margin: 10px 4px 2px;
  padding: 0 2px;
}
.sg-date-popper .el-date-picker__header-label {
  font-family: var(--sg-font-round);
  font-size: 14px;
  font-weight: 700;
  color: var(--sg-brown);
}
.sg-date-popper .el-date-picker__header-label:hover {
  color: var(--sg-coral-deep);
}
.sg-date-popper .el-picker-panel__icon-btn {
  width: 24px;
  height: 24px;
  margin-top: 2px;
  color: #b08a6b;
  border-radius: 10px;
  transition: background 0.15s ease, color 0.15s ease;
}
.sg-date-popper .el-picker-panel__icon-btn:hover {
  color: var(--sg-coral-deep);
  background: rgba(243, 167, 163, 0.2);
}
.sg-date-popper .el-picker-panel__icon-btn svg {
  width: 14px;
  height: 14px;
}
/* 年/月面板：共用同一套珊瑚粉选中语义（ElPlus 格子实为 el-date-table-cell__text） */
.sg-date-popper :is(.el-month-table, .el-year-table) td {
  padding: 4px 0;
}
.sg-date-popper :is(.el-month-table, .el-year-table) td .el-date-table-cell {
  height: 36px;
  padding: 0;
}
.sg-date-popper :is(.el-month-table, .el-year-table) td .el-date-table-cell__text {
  width: 52px;
  height: 34px;
  line-height: 34px;
  border-radius: 18px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--sg-brown);
  transition: background 0.15s ease, color 0.15s ease;
}
.sg-date-popper :is(.el-month-table, .el-year-table) td .el-date-table-cell__text:hover {
  color: var(--sg-brown);
  background: rgba(243, 167, 163, 0.24);
}
.sg-date-popper :is(.el-month-table, .el-year-table) td.disabled .el-date-table-cell__text {
  color: #ddd2c6;
  background: transparent;
}
.sg-date-popper :is(.el-month-table, .el-year-table) td.today .el-date-table-cell__text {
  font-weight: 700;
  color: #fff;
  background: var(--sg-coral-deep);
  box-shadow: 0 4px 12px rgba(232, 141, 136, 0.34), 0 0 0 4px rgba(243, 167, 163, 0.16);
}
.sg-date-popper :is(.el-month-table, .el-year-table) td.current:not(.today):not(.disabled) .el-date-table-cell__text {
  box-sizing: border-box;
  font-weight: 700;
  color: var(--sg-brown);
  background: transparent;
  border: 1.5px solid var(--sg-coral-deep);
  box-shadow: 0 0 0 3px rgba(243, 167, 163, 0.14);
}
</style>
