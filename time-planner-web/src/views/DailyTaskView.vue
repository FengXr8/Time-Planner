<template>
  <div class="daily-page" v-loading="loading" element-loading-background="rgba(247, 239, 226, 0.45)">
    <!-- 未来日期提示 -->
    <div v-if="isFuture" class="future-tip">
      <SgIcon name="spark" :size="16" />
      这是未来日期的任务，勾选表示已提前完成；补记时间将记到今天
    </div>

    <!-- 通栏标题行 -->
    <header class="page-head">
      <div class="head-icon"><SgIcon name="check" :size="22" :stroke-width="2.4" /></div>
      <div class="head-text">
        <h1>今日打卡清单</h1>
        <p>完成今天的小目标，给坚持一朵小花。</p>
      </div>
    </header>

    <!-- 日期行 -->
    <div class="date-row">
      <button type="button" class="nav-btn" @click="shiftDate(-1)" aria-label="前一天">
        <SgIcon name="chevron-left" :size="18" />
      </button>
      <div class="date-label">
        <SgIcon name="calendar" :size="18" />
        <span>{{ dateLabel }}</span>
      </div>
      <button type="button" class="nav-btn" @click="shiftDate(1)" aria-label="后一天">
        <SgIcon name="chevron-right" :size="18" />
      </button>
      <button v-if="date !== todayStr()" type="button" class="sg-btn ghost today-btn" @click="goToday">今天</button>
      <el-date-picker
        :model-value="date"
        popper-class="sg-date-popper"
        type="date"
        value-format="YYYY-MM-DD"
        :clearable="false"
        :show-footer="false"
        class="date-picker"
        @update:model-value="v => v && setDate(v)"
      />
    </div>

    <!-- 两栏 -->
    <div class="layout">
      <!-- 左栏 -->
      <div class="col-main">
        <!-- 进度卡片 -->
        <section class="sg-card card progress-card">
          <div class="ring">
            <svg viewBox="0 0 80 80">
              <circle cx="40" cy="40" r="32" class="ring-bg" />
              <circle cx="40" cy="40" r="32" class="ring-val" :stroke-dasharray="ringDash" />
            </svg>
            <div class="ring-center">
              <b>{{ doneCount }}</b><i>/</i><span>{{ totalCount }}</span>
            </div>
          </div>
          <div class="progress-info">
            <div class="status-text">{{ progressText }}</div>
            <div class="bar-row">
              <div class="bar"><div class="bar-fill" :style="{ width: ratePct + '%' }" /></div>
              <span class="bar-pct">{{ ratePct }}%</span>
            </div>
            <div class="mins-line">预计 {{ loadTotal }} 分钟 · 已完成 {{ loadDone }} 分钟</div>
          </div>
          <svg class="bloom" viewBox="0 0 120 96" aria-hidden="true">
            <path d="M10 88c20-8 32-30 56-38s40-4 50-22" fill="none" stroke="#9cc9a8" stroke-width="2" stroke-linecap="round" />
            <path d="M38 70c-6-6-12-4-13 2s5 8 13 0zM80 38c6-6 12-6 13 0s-5 8-13 0z" fill="#b9dfc8" stroke="#8cc9a8" stroke-width="1.2" />
            <g transform="translate(58 50)">
              <g fill="#f3a7a3">
                <circle cx="0" cy="-6.5" r="4.4" /><circle cx="6.2" cy="-2" r="4.4" /><circle cx="3.8" cy="5.2" r="4.4" /><circle cx="-3.8" cy="5.2" r="4.4" /><circle cx="-6.2" cy="-2" r="4.4" />
              </g>
              <circle r="2.6" fill="#f6c98c" />
            </g>
            <g transform="translate(92 28)">
              <g fill="#f8cdbc">
                <circle cx="0" cy="-5" r="3.4" /><circle cx="4.8" cy="-1.5" r="3.4" /><circle cx="3" cy="4" r="3.4" /><circle cx="-3" cy="4" r="3.4" /><circle cx="-4.8" cy="-1.5" r="3.4" />
              </g>
              <circle r="2" fill="#f3a7a3" />
            </g>
          </svg>
        </section>

        <!-- 操作行 -->
        <div class="action-row">
          <button v-if="canEdit" type="button" class="sg-btn" @click="openCreate">
            <SgIcon name="plus" :size="18" />添加今日任务
          </button>
          <span class="spacer" />
          <button v-if="canRecord" type="button" class="sg-btn ghost" @click="openPickRecord">
            <SgIcon name="clock" :size="18" />补记打卡
          </button>
        </div>

        <!-- 搜索提示 -->
        <div v-if="searchQ" class="sg-card card search-hint">
          <span class="hint-text">搜索「{{ searchQ }}」，找到 {{ filteredTasks.length }} 项</span>
          <button type="button" class="sg-btn ghost clear-btn" @click="clearSearch">清除</button>
        </div>

        <!-- 任务列表（手动学习计划的打卡记录只读，见下方独立列表） -->
        <TaskCardList
          v-if="editableTasks.length || !manualPlanTasks.length"
          :tasks="editableTasks"
          :loading="loading"
          :recorded-blocks="recordedBlocks"
          :can-edit="canEdit"
          :search-q="searchQ"
          :date="date"
          @toggle="onToggle"
          @skip="onSkip"
          @restore="onRestore"
          @record="openRecord"
          @edit="openEdit"
          @delete="onDelete"
          @defer="openDefer"
          @split="openSplit"
          @shorten="openShorten"
          @segment-check="onSegmentCheck"
          @adjust-split="onAdjustSplit"
          @merge-split="onMergeSplit"
        />

        <!-- 手动学习计划的打卡记录：只读，状态变更请回学习计划页 -->
        <div v-if="manualPlanTasks.length" class="ro-list">
          <div
            v-for="t in manualPlanTasks"
            :key="t.id"
            class="ro-card"
            :class="{ clickable: !!t.planId }"
            @click="goPlan(t)"
          >
            <button type="button" class="ro-check" disabled aria-label="已完成（只读）">
              <SgIcon name="check" :size="14" :stroke-width="2.6" />
            </button>
            <div class="ro-body">
              <div class="ro-title">{{ t.title }}</div>
              <div class="ro-tags">
                <span class="ro-src">来自手动学习计划</span>
                <span v-if="t.planTitle" class="ro-plan">{{ t.planTitle }}</span>
                <span class="ro-hint">这条记录请到学习计划页打卡或撤销</span>
              </div>
            </div>
            <span class="ro-mins">{{ t.estMinutes }} 分钟</span>
            <SgIcon v-if="t.planId" name="arrow-right" :size="16" class="ro-arrow" />
          </div>
        </div>

      </div>

      <!-- 右栏 -->
      <aside class="col-side">
        <!-- 连续打卡 -->
        <section class="sg-card card streak-card">
          <h3 class="sg-card-title">
            连续打卡 <span class="streak-num">{{ currentStreak }}</span> 天
          </h3>
          <div v-if="history.length" class="streak-row">
            <div class="streak-line" />
            <div
              v-for="(d, i) in history"
              :key="d.date"
              class="flower-cell"
              :class="{ last: i === history.length - 1 }"
              :title="`${monthDay(d.date)} 完成 ${d.done || 0}/${d.total || 0}`"
            >
              <MiniFlower :state="d.success ? 'done' : 'partial'" />
            </div>
          </div>
          <p v-else class="streak-empty">还没有打卡记录</p>
        </section>

        <!-- 本周迷你日历 -->
        <MiniWeekCalendar :history="history" :current="date" @select="setDate" />

        <!-- 鼓励卡片 -->
        <section class="sg-card card encourage-card">
          <svg class="bloom big" viewBox="0 0 210 150" aria-hidden="true">
            <defs>
              <filter id="wc-bleed" x="-50%" y="-50%" width="200%" height="200%">
                <feGaussianBlur stdDeviation="3.2" />
              </filter>
              <filter id="wc-soft" x="-30%" y="-30%" width="160%" height="160%">
                <feGaussianBlur stdDeviation="0.9" />
              </filter>
              <radialGradient id="g-coral" cx="50%" cy="42%" r="60%">
                <stop offset="0%" stop-color="#fbd4cd" />
                <stop offset="55%" stop-color="#f3a7a3" />
                <stop offset="100%" stop-color="#f3a7a3" stop-opacity="0" />
              </radialGradient>
              <radialGradient id="g-pink" cx="50%" cy="42%" r="60%">
                <stop offset="0%" stop-color="#fce6dc" />
                <stop offset="55%" stop-color="#f8cdbc" />
                <stop offset="100%" stop-color="#f8cdbc" stop-opacity="0" />
              </radialGradient>
              <radialGradient id="g-purple" cx="50%" cy="42%" r="60%">
                <stop offset="0%" stop-color="#e6dcf2" />
                <stop offset="55%" stop-color="#cdbfe6" />
                <stop offset="100%" stop-color="#cdbfe6" stop-opacity="0" />
              </radialGradient>
              <radialGradient id="g-leaf" cx="35%" cy="35%" r="75%">
                <stop offset="0%" stop-color="#c8e8cf" />
                <stop offset="60%" stop-color="#9cc9a8" />
                <stop offset="100%" stop-color="#86bb94" stop-opacity="0.85" />
              </radialGradient>
              <radialGradient id="g-heart" cx="50%" cy="50%" r="50%">
                <stop offset="0%" stop-color="#fbe7b0" />
                <stop offset="100%" stop-color="#f6c98c" />
              </radialGradient>
              <radialGradient id="g-cloud" cx="50%" cy="50%" r="50%">
                <stop offset="0%" stop-color="#ffffff" stop-opacity="0.85" />
                <stop offset="100%" stop-color="#ffffff" stop-opacity="0" />
              </radialGradient>
            </defs>

            <!-- 右上角极淡云朵水彩笔触 -->
            <ellipse cx="176" cy="26" rx="34" ry="13" fill="url(#g-cloud)" filter="url(#wc-bleed)" opacity="0.7" />

            <!-- 枝条水彩晕染底层 -->
            <path d="M208 150 C 186 130, 168 142, 156 116 C 146 96, 168 86, 150 70 C 136 58, 120 72, 112 60"
                  fill="none" stroke="#9cc9a8" stroke-width="5" stroke-linecap="round" opacity="0.32" filter="url(#wc-bleed)" />

            <!-- 空中飘落的樱花花瓣 -->
            <g opacity="0.72" filter="url(#wc-soft)">
              <ellipse cx="98" cy="42" rx="4" ry="6.5" fill="url(#g-coral)" transform="rotate(-22 98 42)" />
              <ellipse cx="120" cy="28" rx="3.2" ry="5.2" fill="url(#g-pink)" transform="rotate(35 120 28)" />
              <ellipse cx="146" cy="36" rx="3.6" ry="5.8" fill="url(#g-purple)" transform="rotate(-10 146 36)" />
            </g>

            <!-- 蜿蜒主枝条 -->
            <path d="M208 150 C 186 130, 168 142, 156 116 C 146 96, 168 86, 150 70 C 136 58, 120 72, 112 60"
                  fill="none" stroke="#8cc9a8" stroke-width="2.4" stroke-linecap="round" opacity="0.92" />

            <!-- 嫩叶：两三片嫩绿椭圆叶 -->
            <g filter="url(#wc-soft)">
              <ellipse cx="132" cy="92" rx="9" ry="5" fill="url(#g-leaf)" transform="rotate(-32 132 92)" />
              <ellipse cx="172" cy="116" rx="10" ry="5.5" fill="url(#g-leaf)" transform="rotate(38 172 116)" />
              <ellipse cx="124" cy="74" rx="7.5" ry="4.2" fill="url(#g-leaf)" transform="rotate(-64 124 74)" />
            </g>

            <!-- 大花：珊瑚粉 + 鹅黄花心 -->
            <g transform="translate(152 104)">
              <circle r="20" fill="url(#g-coral)" opacity="0.5" filter="url(#wc-bleed)" />
              <g fill="url(#g-coral)">
                <ellipse cx="0" cy="-12.5" rx="6.4" ry="9" />
                <ellipse cx="0" cy="-12.5" rx="6.4" ry="9" transform="rotate(72)" />
                <ellipse cx="0" cy="-12.5" rx="6.4" ry="9" transform="rotate(144)" />
                <ellipse cx="0" cy="-12.5" rx="6.4" ry="9" transform="rotate(216)" />
                <ellipse cx="0" cy="-12.5" rx="6.4" ry="9" transform="rotate(288)" />
              </g>
              <circle r="4.6" fill="url(#g-heart)" />
            </g>

            <!-- 小花：浅粉 -->
            <g transform="translate(118 58)">
              <circle r="12" fill="url(#g-pink)" opacity="0.45" filter="url(#wc-bleed)" />
              <g fill="url(#g-pink)">
                <ellipse cx="0" cy="-7.5" rx="3.8" ry="5.6" />
                <ellipse cx="0" cy="-7.5" rx="3.8" ry="5.6" transform="rotate(72)" />
                <ellipse cx="0" cy="-7.5" rx="3.8" ry="5.6" transform="rotate(144)" />
                <ellipse cx="0" cy="-7.5" rx="3.8" ry="5.6" transform="rotate(216)" />
                <ellipse cx="0" cy="-7.5" rx="3.8" ry="5.6" transform="rotate(288)" />
              </g>
              <circle r="2.6" fill="url(#g-heart)" />
            </g>

            <!-- 小花：淡紫 -->
            <g transform="translate(180 70)">
              <circle r="13" fill="url(#g-purple)" opacity="0.45" filter="url(#wc-bleed)" />
              <g fill="url(#g-purple)">
                <ellipse cx="0" cy="-8.2" rx="4.2" ry="6" />
                <ellipse cx="0" cy="-8.2" rx="4.2" ry="6" transform="rotate(72)" />
                <ellipse cx="0" cy="-8.2" rx="4.2" ry="6" transform="rotate(144)" />
                <ellipse cx="0" cy="-8.2" rx="4.2" ry="6" transform="rotate(216)" />
                <ellipse cx="0" cy="-8.2" rx="4.2" ry="6" transform="rotate(288)" />
              </g>
              <circle r="2.8" fill="url(#g-heart)" />
            </g>
          </svg>
          <p class="encourage-text">{{ encourageText }}</p>
        </section>
      </aside>
    </div>

    <!-- 新增 / 编辑 -->
    <el-dialog v-model="dialog" class="sg-dialog" append-to-body :title="editingId ? '编辑任务' : '添加今日任务'" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务标题">
          <el-input v-model="form.title" maxlength="200" placeholder="例如：高数第三章习题" />
        </el-form-item>
        <el-form-item label="预估分钟">
          <el-input-number
            v-model="form.estMinutes"
            :min="1"
            :max="1440"
            :step="10"
            controls-position="right"
            style="width: 160px"
            :disabled="editingHasSegments"
          />
          <span class="unit">分钟</span>
          <span v-if="editingHasSegments" class="hint-inline">（已拆分任务不可修改总时长，请先取消拆分）</span>
        </el-form-item>
        <el-form-item label="优先级">
          <el-radio-group v-model="form.priority">
            <el-radio :value="1">核心</el-radio>
            <el-radio :value="2">重要</el-radio>
            <el-radio :value="3">可选</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dlg-footer">
          <button type="button" class="sg-btn ghost" @click="dialog = false">取消</button>
          <button type="button" class="sg-btn" :disabled="saving" @click="submit">{{ saving ? '保存中…' : '保存' }}</button>
        </div>
      </template>
    </el-dialog>

    <!-- 补记打卡：选择已完成任务 -->
    <el-dialog v-model="pickDialog" class="sg-dialog" append-to-body title="选择要补记的任务" width="420px">
      <div v-if="doneTasks.length" class="pick-list">
        <button
          v-for="t in doneTasks"
          :key="t.id"
          type="button"
          class="pick-item"
          :class="{ 'is-recorded': !!recordedBlocks[t.id] }"
          @click="pickTask(t)"
        >
          <span class="pick-title">{{ t.title }}</span>
          <span class="pick-meta">{{ t.estMinutes }} 分钟</span>
          <span class="pick-tag" :class="recordedBlocks[t.id] ? 'done' : 'todo'">
            <SgIcon v-if="recordedBlocks[t.id]" name="check" :size="12" />
            {{ recordedBlocks[t.id] ? '已补记' : '未补记' }}
          </span>
          <SgIcon name="chevron-right" :size="16" class="pick-arrow" />
        </button>
      </div>
      <div v-else class="sg-empty">
        <SgIcon name="clock" :size="36" :stroke-width="1.4" />
        <span>还没有已完成的任务，先打卡一项吧</span>
      </div>
      <template #footer>
        <div class="dlg-footer">
          <button type="button" class="sg-btn ghost" @click="pickDialog = false">关闭</button>
        </div>
      </template>
    </el-dialog>

    <!-- 补记时间 -->
    <el-dialog
      v-model="recordDialog"
      class="sg-dialog"
      append-to-body
      :title="editingBlockId ? '编辑补记时间' : '补记时间'"
      width="420px"
    >
      <el-form label-width="72px">
        <el-form-item label="任务"><span class="record-task">{{ recordTask?.title }}</span></el-form-item>
        <el-form-item label="分类">
          <el-select v-model="recordForm.categoryId" style="width: 100%" placeholder="选择分类">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期"><span>{{ recordForm.date }}</span></el-form-item>
        <el-form-item label="时间">
          <el-time-picker v-model="recordForm.startTime" format="HH:mm" value-format="HH:mm" placeholder="开始" style="width: 44%" />
          <span class="time-sep">至</span>
          <el-time-picker v-model="recordForm.endTime" format="HH:mm" value-format="HH:mm" placeholder="结束" style="width: 44%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="recordForm.note" maxlength="200" placeholder="选填，默认使用任务标题" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dlg-footer">
          <button type="button" class="sg-btn ghost" @click="recordDialog = false">取消</button>
          <button type="button" class="sg-btn" :disabled="recordSaving" @click="submitRecord">{{ recordSaving ? '保存中…' : '保存' }}</button>
        </div>
      </template>
    </el-dialog>

    <!-- 顺延 -->
    <el-dialog v-model="deferDialog" class="sg-dialog" append-to-body title="顺延任务" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务"><span>{{ deferTask?.title }}</span></el-form-item>
        <el-form-item label="顺延到">
          <el-date-picker
            v-model="deferTarget"
            type="date"
            value-format="YYYY-MM-DD"
            :disabled-date="isPastDate"
            popper-class="sg-date-popper"
            placeholder="选择目标日期"
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <div v-if="deferImpact" class="impact-preview">
        <div>目标日：{{ deferTarget }}</div>
        <div>目标日已有任务：{{ deferImpact.existing }} 分钟</div>
        <div>本任务时长：{{ deferTask?.estMinutes }} 分钟</div>
        <div :class="{ over: deferImpact.over }">
          顺延合计：<b>{{ deferImpact.total }}</b> 分钟
          <span v-if="deferImpact.cap">（当日容量约 {{ deferImpact.cap }} 分钟）</span>
        </div>
        <div v-if="deferImpact.over" class="impact-warn">顺延将导致目标日超出常规容量，建议拆分或缩短。</div>
      </div>
      <template #footer>
        <div class="dlg-footer">
          <button type="button" class="sg-btn ghost" @click="deferDialog = false">取消</button>
          <button type="button" class="sg-btn" :disabled="!deferTarget || actionLoading" @click="submitDefer">{{ actionLoading ? '处理中…' : '确认顺延' }}</button>
        </div>
      </template>
    </el-dialog>

    <!-- 拆分 / 调整拆分 -->
    <SplitTaskDialog
      v-model="splitDialog"
      :task="splitTask"
      :initial-segments="splitInitialSegments"
      @submitted="() => reload()"
    />

    <!-- 缩短 -->
    <el-dialog v-model="shortenDialog" class="sg-dialog" append-to-body title="缩短任务时长" width="420px">
      <el-form label-width="72px">
        <el-form-item label="任务"><span>{{ shortenTask?.title }}</span></el-form-item>
        <el-form-item label="当前时长"><span>{{ shortenTask?.estMinutes }} 分钟</span></el-form-item>
        <el-form-item label="缩短为">
          <el-input-number v-model="shortenMinutes" :min="10" :max="(shortenTask?.estMinutes || 30) - 10" :step="10" />
          <span class="unit">分钟</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dlg-footer">
          <button type="button" class="sg-btn ghost" @click="shortenDialog = false">取消</button>
          <button type="button" class="sg-btn" :disabled="actionLoading" @click="submitShorten">{{ actionLoading ? '处理中…' : '确认缩短' }}</button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listDailyTasks,
  getDailyStats,
  createDailyTask,
  updateDailyTask,
  changeDailyTaskStatus,
  deleteDailyTask,
  deferDailyTask,
  splitDailyTask,
  shortenDailyTask,
  changeSegmentStatus,
  mergeDailyTask
} from '../api/dailyTask'
import { createTimeBlock, listTimeBlocks, updateTimeBlock } from '../api/timeBlock'
import { listCategories } from '../api/category'
import { useUserStore } from '../stores/user'
import {
  createRecordDraft,
  createEditDraft,
  buildRecordNote,
  parseTaskId,
  validateRecordForm,
  buildTimeBlockPayload
} from '../utils/taskTimeRecord'
import SgIcon from '../components/sg/SgIcon.vue'
import MiniFlower from './daily/MiniFlower.vue'
import MiniWeekCalendar from './daily/MiniWeekCalendar.vue'
import TaskCardList from './daily/TaskCardList.vue'
import SplitTaskDialog from './daily/SplitTaskDialog.vue'
import { completedMinutes, plannedMinutes } from './daily/taskSegmentCore'

const pad = n => String(n).padStart(2, '0')
const todayStr = () => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const isValidDate = s =>
  typeof s === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(s) && !isNaN(new Date(`${s}T00:00:00`).getTime())
const normalizeDate = q => (isValidDate(q) ? q : todayStr())
const monthDay = s => {
  const [, m, d] = String(s || '').split('-')
  return m ? `${Number(m)}月${Number(d)}日` : s
}

const route = useRoute()
const router = useRouter()
const store = useUserStore()

// URL 为单一数据源：date / q 均来自 route.query，变化时 watch 重新加载
const date = ref(normalizeDate(route.query.date))
const list = ref([])
const stats = ref({ todayStats: {}, currentStreak: 0, history: [] })
const loading = ref(false)
let loadSeq = 0

const canEdit = computed(() => store.hasPermission('task:edit'))
const canRecord = computed(() => store.hasPermission('timeblock:view'))

const today = computed(() => stats.value.todayStats || {})
const history = computed(() => stats.value.history || [])
const currentStreak = computed(() => stats.value.currentStreak || 0)
const totalCount = computed(() => today.value.total ?? 0)
const doneCount = computed(() => today.value.done ?? 0)
const ratePct = computed(() => Math.min(Math.round(Number(today.value.completionRate ?? 0) || 0), 100))
const isFuture = computed(() => date.value > todayStr())

const dateLabel = computed(() => {
  const [y, m, d] = date.value.split('-').map(Number)
  return `${y}年${m}月${d}日 ${WEEK[new Date(`${date.value}T00:00:00`).getDay()]}`
})

// 进度卡片分钟数：由当前任务列表前端求和（全量，不受搜索影响）
// 已拆分任务按已完成分段分钟累加，未拆分任务按原规则整段计。
const loadStat = computed(() => {
  const total = list.value.reduce((s, t) => s + plannedMinutes(t), 0)
  const done = list.value.reduce((s, t) => s + completedMinutes(t), 0)
  return { total, done }
})
const loadTotal = computed(() => loadStat.value.total)
const loadDone = computed(() => loadStat.value.done)

const progressText = computed(() => {
  const t = totalCount.value
  const d = doneCount.value
  if (t === 0) return '今天还没有任务'
  if (d >= t) return '全部完成，今天真棒！'
  return `已完成 ${d} 项，还有 ${t - d} 项加油`
})

const encourageText = computed(() => {
  const t = totalCount.value
  const d = doneCount.value
  if (t > 0 && d >= t) return '全部完成，今天真是太棒啦！'
  if (ratePct.value >= 80) return '今天已经很棒啦，继续保持！'
  return '慢慢来，每完成一项都是进步。'
})

// 完成率环：r=32
const RING_C = 2 * Math.PI * 32
const ringDash = computed(() => `${(ratePct.value / 100) * RING_C} ${RING_C}`)

// 排序：待办 → 已完成 → 已跳过；组内保持后端顺序（sortOrder 升序，再 id 升序）
const sortedTasks = computed(() => {
  const order = { TODO: 0, DONE: 1, SKIPPED: 2 }
  return [...list.value].sort((a, b) => {
    const o = (order[a.status] ?? 9) - (order[b.status] ?? 9)
    if (o !== 0) return o
    const s = (a.sortOrder ?? 0) - (b.sortOrder ?? 0)
    if (s !== 0) return s
    return (a.id ?? 0) - (b.id ?? 0)
  })
})

// 搜索：route.query.q，对标题做不区分大小写的包含匹配；进度/统计始终全量
const searchQ = computed(() => {
  const q = route.query.q
  return typeof q === 'string' ? q.trim() : ''
})
const filteredTasks = computed(() => {
  const q = searchQ.value.toLowerCase()
  if (!q) return sortedTasks.value
  return sortedTasks.value.filter(t => String(t.title || '').toLowerCase().includes(q))
})

// 手动学习计划的打卡记录（source=MANUAL_PLAN）只读：
// 状态只能在学习计划详情页打卡/撤销，本页不提供任何状态变更入口
const isManualPlanRow = t => t && t.source === 'MANUAL_PLAN'
const manualPlanTasks = computed(() => filteredTasks.value.filter(isManualPlanRow))
const editableTasks = computed(() => filteredTasks.value.filter(t => !isManualPlanRow(t)))

/** 只读记录点击：直达对应的手动学习计划详情 */
function goPlan(row) {
  if (!row.planId) return
  router.push({ path: '/study-plan', query: { planId: String(row.planId) } })
}

const doneTasks = computed(() => list.value.filter(t => t.status === 'DONE'))

// ---------- 日期导航（统一走 URL，触发 watch 重新加载） ----------
function setDate(d) {
  router.replace({ query: { ...route.query, date: d } })
}
function shiftDate(n) {
  const d = new Date(`${date.value}T00:00:00`)
  d.setDate(d.getDate() + n)
  setDate(`${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`)
}
function goToday() {
  setDate(todayStr())
}
function clearSearch() {
  const q = { ...route.query }
  delete q.q
  router.replace({ query: q })
}

// ---------- 数据加载 ----------
async function reload() {
  loading.value = true
  const seq = ++loadSeq
  try {
    const [tasks, stat] = await Promise.all([listDailyTasks(date.value), getDailyStats(date.value)])
    if (seq !== loadSeq) return // 已被更新的请求取代，丢弃旧结果
    list.value = tasks || []
    stats.value = stat || { todayStats: {}, currentStreak: 0, history: [] }
  } catch {
    // 拦截器已自动弹出错误提示，保留旧数据避免白屏
  } finally {
    if (seq === loadSeq) loading.value = false
  }
  await loadRecorded()
}

const recordedBlocks = ref({})
async function loadRecorded() {
  if (!canRecord.value) {
    recordedBlocks.value = {}
    return
  }
  try {
    const blocks = await listTimeBlocks(date.value)
    const map = {}
    ;(blocks || []).forEach(b => {
      const tid = parseTaskId(b.source)
      if (tid) map[tid] = b
    })
    recordedBlocks.value = map
  } catch {
    recordedBlocks.value = {}
  }
}

// ---------- 新增 / 编辑 ----------
const saving = ref(false)
const dialog = ref(false)
const editingId = ref(null)
const form = reactive({ title: '', estMinutes: 30, priority: 2 })

function openCreate() {
  editingId.value = null
  form.title = ''
  form.estMinutes = 30
  form.priority = 2
  dialog.value = true
}
const editingHasSegments = computed(() => {
  if (!editingId.value) return false
  const row = list.value.find(t => t.id === editingId.value)
  return row && Array.isArray(row.segments) && row.segments.length > 0
})

function openEdit(row) {
  editingId.value = row.id
  form.title = row.title
  form.estMinutes = row.estMinutes || 30
  form.priority = row.priority || 2
  dialog.value = true
}
async function submit() {
  if (!form.title.trim()) {
    ElMessage.warning('请填写任务标题')
    return
  }
  const payload = {
    taskDate: date.value,
    title: form.title.trim(),
    estMinutes: form.estMinutes,
    priority: form.priority
  }
  saving.value = true
  try {
    if (editingId.value) {
      await updateDailyTask(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await createDailyTask(payload)
      ElMessage.success('已添加')
    }
    dialog.value = false
    await reload()
  } finally {
    saving.value = false
  }
}

// ---------- 勾选 / 跳过 / 恢复 / 删除 ----------
async function onToggle(row, checked) {
  await changeDailyTaskStatus(row.id, checked ? 'DONE' : 'TODO')
  await reload()
}
async function onSkip(row) {
  await changeDailyTaskStatus(row.id, 'SKIPPED')
  ElMessage.success('已跳过')
  await reload()
}
async function onRestore(row) {
  await changeDailyTaskStatus(row.id, 'TODO')
  ElMessage.success('已恢复为待办')
  await reload()
}
async function onDelete(row) {
  try {
    await ElMessageBox.confirm(`删除任务「${row.title}」？`, '确认', {
      type: 'warning',
      customClass: 'sg-msgbox'
    })
  } catch {
    return
  }
  await deleteDailyTask(row.id)
  ElMessage.success('已删除')
  await reload()
}

// ---------- 补记打卡 ----------
const pickDialog = ref(false)
const recordDialog = ref(false)
const recordSaving = ref(false)
const recordTask = ref(null)
const categories = ref([])
const recordForm = reactive({ categoryId: null, date: '', startTime: '', endTime: '', note: '' })
const editingBlockId = ref(null)

function openPickRecord() {
  pickDialog.value = true
}
function pickTask(t) {
  pickDialog.value = false
  openRecord(t)
}
async function openRecord(row) {
  recordTask.value = row
  const block = recordedBlocks.value[row.id]
  editingBlockId.value = block ? block.id : null
  if (!categories.value.length) {
    categories.value = await listCategories()
  }
  Object.assign(recordForm, block ? createEditDraft(block) : createRecordDraft(row, categories.value, todayStr()))
  recordDialog.value = true
}
async function submitRecord() {
  const error = validateRecordForm(recordForm, todayStr())
  if (error) {
    ElMessage.warning(error)
    return
  }
  recordSaving.value = true
  try {
    const payload = buildTimeBlockPayload(recordForm, recordTask.value.id)
    payload.note = buildRecordNote(recordForm.note.trim() || recordTask.value.title)
    if (editingBlockId.value) {
      await updateTimeBlock(editingBlockId.value, payload)
      ElMessage.success('已更新补记时间')
    } else {
      const created = await createTimeBlock(payload)
      ElMessage.success(created && created.length > 1 ? `已记录，跨天拆分为 ${created.length} 条` : '已记入时间记录')
    }
    recordDialog.value = false
    await reload()
  } finally {
    recordSaving.value = false
  }
}

// ---------- 顺延 / 拆分 / 缩短 ----------
const actionLoading = ref(false)
const isPastDate = d => {
  const t = new Date()
  t.setHours(0, 0, 0, 0)
  return d.getTime() < t.getTime()
}

// 顺延
const deferDialog = ref(false)
const deferTask = ref(null)
const deferTarget = ref('')
const deferImpact = computed(() => {
  if (!deferTask.value || !deferTarget.value) return null
  const existing = list.value
    .filter(t => t.taskDate === deferTarget.value && t.status !== 'SKIPPED')
    .reduce((s, t) => s + (t.estMinutes || 0), 0)
  const total = existing + (deferTask.value.estMinutes || 0)
  const cap = 300
  return { existing, total, cap, over: total > cap }
})
function openDefer(task) {
  deferTask.value = task
  deferTarget.value = ''
  deferDialog.value = true
}
async function submitDefer() {
  if (!deferTarget.value) return
  actionLoading.value = true
  try {
    await deferDailyTask(deferTask.value.id, deferTarget.value)
    ElMessage.success(`已顺延到 ${deferTarget.value}`)
    deferDialog.value = false
    await reload()
  } finally {
    actionLoading.value = false
  }
}

// 拆分 / 调整拆分：统一由 SplitTaskDialog 组件承载
const splitDialog = ref(false)
const splitTask = ref(null)
const splitInitialSegments = computed(() => {
  // 调整拆分时传入现有分段分钟数；普通拆分返回 null
  const t = splitTask.value
  if (!t) return null
  if (Array.isArray(t.segments) && t.segments.length > 0) {
    return t.segments.map(s => s.estMinutes)
  }
  return null
})
function openSplit(task) {
  splitTask.value = task
  splitDialog.value = true
}

// 从 TaskSegmentPanel 底部按钮触发调整 / 取消拆分 / 单段打卡
function onAdjustSplit(task) { splitTask.value = task; splitDialog.value = true }
async function onMergeSplit(task) {
  try {
    await ElMessageBox.confirm(
      `确定取消「${task.title}」的拆分？分段行将被删除，该任务会合并成一整段。`,
      '取消拆分',
      { confirmButtonText: '确定取消', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch { return }
  actionLoading.value = true
  try {
    await mergeDailyTask(task.id)
    ElMessage.success('已取消拆分')
    await reload()
  } catch (e) { /* request 层已拦截 */ } finally { actionLoading.value = false }
}
async function onSegmentCheck({ taskId, segmentId, status }) {
  try {
    await changeSegmentStatus(taskId, segmentId, status)
    await reload()
  } catch (e) { /* request 层已拦截 */ }
}

// 缩短
const shortenDialog = ref(false)
const shortenTask = ref(null)
const shortenMinutes = ref(30)
function openShorten(task) {
  shortenTask.value = task
  shortenMinutes.value = Math.max(10, (task.estMinutes || 60) - 30)
  shortenDialog.value = true
}
async function submitShorten() {
  const m = Number(shortenMinutes.value)
  if (m < 10 || m >= (shortenTask.value?.estMinutes || 0)) {
    ElMessage.warning('缩短后时长至少 10 分钟且小于当前时长')
    return
  }
  actionLoading.value = true
  try {
    await shortenDailyTask(shortenTask.value.id, m)
    ElMessage.success(`已缩短为 ${m} 分钟`)
    shortenDialog.value = false
    await reload()
  } finally {
    actionLoading.value = false
  }
}

// ---------- 生命周期：URL 变化重新加载 + 初次加载 ----------
watch(
  () => [route.query.date, route.query.q],
  () => {
    date.value = normalizeDate(route.query.date)
    reload()
  }
)
onMounted(reload)
</script>

<style scoped>
.daily-page {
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

/* 未来日期提示条 */
.future-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 16px;
  background: rgba(255, 251, 244, 0.8);
  border: 1.5px solid rgba(246, 201, 140, 0.45);
  border-radius: var(--sg-radius);
  color: var(--sg-brown-2);
  font-size: 13px;
}
.future-tip :deep(svg) {
  color: var(--sg-tangerine-deep);
}

/* ---------- 通栏标题 ---------- */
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

/* ---------- 日期行 ---------- */
.date-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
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
.date-label {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 0 6px;
  font-family: var(--sg-font-round);
  font-size: 15px;
  font-weight: 700;
  color: var(--sg-brown);
}
.today-btn {
  height: 38px;
  padding: 0 16px;
  font-size: 13px;
}
.date-picker {
  width: 150px;
}
.date-row :deep(.el-input__wrapper) {
  height: 38px;
  min-height: 38px;
  padding: 0 12px;
  border-radius: var(--sg-radius);
  background: rgba(255, 251, 244, 0.78);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.16) inset;
}
.date-row :deep(.el-input__prefix) {
  color: #b08a6b;
}
.date-row :deep(.el-input__inner) {
  height: 38px;
  line-height: 38px;
}

/* ---------- 两栏 ---------- */
.layout {
  display: grid;
  grid-template-columns: 1.62fr 1fr;
  gap: 16px;
  align-items: start;
}
.col-main,
.col-side {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}
.card {
  padding: 18px;
}

/* ---------- 进度卡片 ---------- */
.progress-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 18px;
  overflow: hidden;
}
.ring {
  position: relative;
  width: 84px;
  height: 84px;
  flex-shrink: 0;
}
.ring svg {
  width: 100%;
  height: 100%;
  transform: rotate(-90deg);
}
.ring-bg {
  fill: none;
  stroke: rgba(91, 70, 54, 0.1);
  stroke-width: 9;
}
.ring-val {
  fill: none;
  stroke: var(--sg-coral-deep);
  stroke-width: 9;
  stroke-linecap: round;
  transition: stroke-dasharray 0.3s ease;
}
.ring-center {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 1px;
}
.ring-center b {
  font-family: var(--sg-font-round);
  font-size: 24px;
  font-weight: 700;
  color: var(--sg-coral-deep);
  line-height: 1;
}
.ring-center i {
  font-style: normal;
  font-size: 15px;
  color: var(--sg-brown-3);
  line-height: 1;
}
.ring-center span {
  font-size: 14px;
  font-weight: 700;
  color: var(--sg-brown-2);
  line-height: 1;
}
.progress-info {
  flex: 1;
  min-width: 0;
}
.status-text {
  font-size: 15px;
  font-weight: 700;
  color: var(--sg-brown);
}
.bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 9px 0 7px;
}
.bar {
  flex: 1;
  height: 10px;
  border-radius: 999px;
  background: rgba(91, 70, 54, 0.08);
  overflow: hidden;
}
.bar-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--sg-mint), var(--sg-mint-deep));
  transition: width 0.3s ease;
}
.bar-pct {
  font-size: 13px;
  font-weight: 700;
  color: var(--sg-brown-2);
}
.mins-line {
  font-size: 12px;
  color: var(--sg-brown-3);
}
.bloom {
  position: absolute;
  pointer-events: none;
  opacity: 0.95;
}
.progress-card .bloom {
  top: -8px;
  right: -6px;
  width: 130px;
  height: auto;
}

/* ---------- 操作行 ---------- */
.action-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.spacer {
  flex: 1;
}

/* ---------- 搜索提示 ---------- */
.search-hint {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
}
.hint-text {
  font-size: 13px;
  color: var(--sg-brown-2);
}
.clear-btn {
  height: 32px;
  padding: 0 14px;
  font-size: 12.5px;
}

/* ---------- 连续打卡 ---------- */
.streak-num {
  margin-left: 4px;
  font-family: var(--sg-font-round);
  font-size: 22px;
  color: var(--sg-coral-deep);
}
.streak-row {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 2px 6px;
}
.streak-line {
  position: absolute;
  left: 10px;
  right: 10px;
  top: 50%;
  height: 2px;
  background: rgba(243, 167, 163, 0.28);
  border-radius: 2px;
}
.flower-cell {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
}
.flower-cell.last {
  border: 1.5px solid var(--sg-coral-deep);
  border-radius: 50%;
  box-shadow: 0 0 0 3px rgba(243, 167, 163, 0.16);
}
.streak-empty {
  margin: 8px 0 0;
  font-size: 12.5px;
  color: var(--sg-brown-3);
  text-align: center;
}

/* ---------- 鼓励卡片 ---------- */
.encourage-card {
  position: relative;
  min-height: 120px;
  overflow: hidden;
  border-radius: 18px;
  background-color: #F7EFE2;
  box-shadow: 0 8px 24px -10px rgba(120, 90, 60, 0.16), 0 2px 6px rgba(120, 90, 60, 0.05);
}
.encourage-card::before {
  content: "";
  position: absolute;
  inset: 0;
  z-index: 0;
  border-radius: inherit;
  background:
    radial-gradient(125% 100% at 6% 100%, rgba(243, 167, 163, 0.28), transparent 54%),
    radial-gradient(120% 95% at 96% 4%, rgba(156, 201, 168, 0.26), transparent 56%),
    radial-gradient(85% 75% at 45% 28%, rgba(255, 255, 255, 0.6), transparent 72%),
    url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='120' height='120'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.9' numOctaves='2' stitchTiles='stitch'/%3E%3CfeColorMatrix type='saturate' values='0'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)' opacity='0.4'/%3E%3C/svg%3E");
  background-blend-mode: normal, normal, normal, multiply;
  pointer-events: none;
}
.encourage-card .bloom {
  right: -10px;
  bottom: -8px;
  width: 185px;
  height: auto;
  z-index: 0;
}
.encourage-text {
  position: relative;
  z-index: 1;
  max-width: 70%;
  margin: 0;
  font-family: var(--sg-font-round);
  font-size: 17px;
  font-weight: 700;
  line-height: 1.7;
  color: var(--sg-brown);
  transform: rotate(-1deg);
}

/* ---------- 弹窗内容 ---------- */
.unit {
  margin-left: 8px;
  font-size: 13px;
  color: var(--sg-brown-3);
}
.record-task {
  color: var(--sg-brown);
  font-weight: 600;
}
.time-sep {
  margin: 0 8px;
  color: var(--sg-brown-3);
}
.dlg-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}

/* 选择已完成任务 */
.pick-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.pick-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  border: 1.5px solid var(--sg-line);
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.55);
  cursor: pointer;
  text-align: left;
  font: inherit;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.pick-item:hover {
  border-color: var(--sg-coral-deep);
  background: rgba(243, 167, 163, 0.1);
}
.pick-item.is-recorded {
  border-color: rgba(140, 201, 168, 0.45);
  background: rgba(140, 201, 168, 0.12);
}
.pick-item.is-recorded:hover {
  border-color: var(--sg-mint-deep);
  background: rgba(140, 201, 168, 0.2);
}
.pick-title {
  flex: 1;
  min-width: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--sg-brown);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pick-meta {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--sg-brown-3);
}
.pick-tag {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  font-family: var(--sg-font-round);
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
}
.pick-tag.done {
  color: var(--sg-mint-deep);
  background: rgba(140, 201, 168, 0.2);
  border: 1px solid rgba(140, 201, 168, 0.5);
}
.pick-tag.todo {
  color: var(--sg-coral-deep);
  background: rgba(243, 167, 163, 0.14);
  border: 1px dashed rgba(232, 141, 136, 0.55);
}
.pick-arrow {
  color: var(--sg-brown-3);
}

/* 顺延容量预览 */
.impact-preview {
  margin-top: 4px;
  padding: 10px 12px;
  background: rgba(255, 255, 255, 0.55);
  border: 1px dashed rgba(91, 70, 54, 0.14);
  border-radius: 14px;
  font-size: 13px;
  color: var(--sg-brown-2);
  line-height: 1.9;
}
.impact-preview .over {
  color: var(--sg-coral-deep);
}
.impact-warn {
  margin-top: 4px;
  font-size: 12px;
  color: var(--sg-tangerine-deep);
}

/* 拆分 */
.split-rows {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.split-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.mini-link {
  border: none;
  background: transparent;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--sg-sky-deep);
  cursor: pointer;
}
.mini-link.danger {
  color: var(--sg-coral-deep);
}
.over {
  color: var(--sg-coral-deep);
}
.hint {
  margin-left: 8px;
  font-size: 12px;
  color: var(--sg-brown-3);
}

/* 本页按钮禁用态（全局类补充） */
:deep(.sg-btn:disabled) {
  opacity: 0.45;
  cursor: not-allowed;
  transform: none;
  box-shadow: none;
  filter: none;
}

/* ---------- 窄屏：两栏变单栏 ---------- */
@media (max-width: 992px) {
  .layout {
    grid-template-columns: 1fr;
  }
}

.hint-inline {
  font-size: 12px; color: var(--text-muted, #999); margin-left: 6px;
}
</style>

<style>
/* 弹窗 / 确认框 / 日期弹层：统一 18px 圆角与奶油纸纹（挂在 body 下，需全局样式） */
.sg-dialog,
.sg-msgbox,
.sg-date-popper {
  --el-border-radius-base: 18px;
}

.el-dialog.sg-dialog {
  border-radius: 18px;
  background: #fffbf4;
  font-family: var(--sg-font);
}
.el-dialog.sg-dialog .el-dialog__header {
  padding: 18px 20px 8px;
}
.el-dialog.sg-dialog .el-dialog__title {
  font-family: var(--sg-font-round);
  font-size: 16px;
  font-weight: 700;
  color: #5b4636;
}
.el-dialog.sg-dialog .el-dialog__footer {
  padding: 8px 20px 18px;
}

.el-message-box.sg-msgbox {
  border-radius: 18px;
  background: #fffbf4;
  font-family: var(--sg-font);
}
.el-message-box.sg-msgbox .el-message-box__title {
  font-family: var(--sg-font-round);
  color: #5b4636;
}

/* 弹层内输入控件（teleport 到 body，scoped 的 :deep 不再命中） */
.el-dialog.sg-dialog .el-input__wrapper,
.el-dialog.sg-dialog .el-select__wrapper,
.el-dialog.sg-dialog .el-textarea__inner {
  border-radius: 18px;
  background: rgba(255, 251, 244, 0.85);
  box-shadow: 0 0 0 1.5px rgba(91, 70, 54, 0.14) inset;
}

/* ---------- 日期选择器弹层：复用时间记录页的奶油纸纹 + 珊瑚粉选中样式 ---------- */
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
.sg-date-popper .el-date-table th {
  padding: 6px 0;
  border-bottom: none;
  font-size: 12px;
  font-weight: 600;
  color: #b39a86;
}
.sg-date-popper .el-date-table td {
  padding: 3px 0;
}
.sg-date-popper .el-date-table td .el-date-table-cell {
  height: 32px;
  padding: 0;
}
.sg-date-popper .el-date-table-cell__text {
  width: 32px;
  height: 32px;
  margin: 0 auto;
  border-radius: 18px;
  font-size: 12.5px;
  font-weight: 600;
  line-height: 32px;
  color: var(--sg-brown);
  transition: background 0.15s ease, color 0.15s ease;
}
.sg-date-popper .el-date-table td.prev-month .el-date-table-cell__text,
.sg-date-popper .el-date-table td.next-month .el-date-table-cell__text {
  color: #cdbfae;
}
.sg-date-popper .el-date-table td.available:hover .el-date-table-cell__text {
  color: var(--sg-brown);
  background: rgba(243, 167, 163, 0.24);
}
.sg-date-popper .el-date-table td.disabled .el-date-table-cell__text {
  color: #ddd2c6;
  background: transparent;
}
.sg-date-popper .el-date-table td.today .el-date-table-cell__text {
  font-weight: 700;
  color: #fff;
  background: var(--sg-coral-deep);
  box-shadow: 0 4px 12px rgba(232, 141, 136, 0.34), 0 0 0 4px rgba(243, 167, 163, 0.16);
}
.sg-date-popper .el-date-table td.current:not(.today):not(.disabled) .el-date-table-cell__text {
  box-sizing: border-box;
  font-weight: 700;
  color: var(--sg-brown);
  background: transparent;
  border: 1.5px solid var(--sg-coral-deep);
  box-shadow: 0 0 0 3px rgba(243, 167, 163, 0.14);
}

/* ---------- 手动学习计划的只读打卡记录 ---------- */
.ro-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 10px;
}
.ro-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  background: rgba(255, 251, 244, 0.72);
  border: 1.5px dashed rgba(91, 70, 54, 0.18);
  border-radius: var(--sg-radius);
}
.ro-card.clickable { cursor: pointer; }
.ro-card.clickable:hover {
  border-color: rgba(185, 223, 200, 0.85);
  background: rgba(255, 251, 244, 0.92);
}
.ro-check {
  flex-shrink: 0;
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  padding: 0;
  border: 1.6px solid var(--sg-mint-deep);
  border-radius: 6px;
  background: var(--sg-mint-deep);
  color: #fff;
  opacity: 0.55;
  cursor: not-allowed;
}
.ro-body { flex: 1; min-width: 0; }
.ro-title {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--sg-brown-3);
  line-height: 1.4;
  word-break: break-word;
}
.ro-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 5px;
}
.ro-src {
  padding: 1px 10px;
  border-radius: 999px;
  background: rgba(185, 223, 200, 0.42);
  color: #3f7d5a;
  font-size: 11.5px;
  font-weight: 700;
  font-family: var(--sg-font-round);
}
.ro-plan { font-size: 11.5px; color: var(--sg-brown-3); }
.ro-hint { font-size: 11.5px; color: var(--sg-brown-3); }
.ro-mins { flex-shrink: 0; font-size: 12.5px; color: var(--sg-brown-2); white-space: nowrap; }
.ro-arrow { flex-shrink: 0; color: var(--sg-brown-3); }
</style>
