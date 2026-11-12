<template>
  <el-drawer :model-value="modelValue" :size="'720px'" destroy-on-close
             @update:model-value="v => emit('update:modelValue', v)">
    <template #header>
      <div class="drawer-header">
        <span>滚动重排 · {{ plan?.title }}</span>
        <el-tag v-if="preview" size="small" type="info">当前 v{{ preview.baseVersion }}</el-tag>
      </div>
    </template>

    <el-tabs v-model="tab">
      <!-- 重排预览 -->
      <el-tab-pane label="重排预览" name="preview">
        <div v-loading="loading" class="preview-body">
          <template v-if="preview">
            <!-- 14 天执行摘要 -->
            <div class="stats">
              <div class="stat">
                <span class="stat-value">{{ rateText }}</span>
                <span class="stat-label">完成率</span>
              </div>
              <div class="stat">
                <span class="stat-value">{{ preview.stats.dueCount }} / {{ preview.stats.doneCount }}</span>
                <span class="stat-label">到期 / 完成</span>
              </div>
              <div class="stat" :class="{ warn: preview.stats.delayedCount > 0 }">
                <span class="stat-value">{{ preview.stats.delayedCount }}</span>
                <span class="stat-label">延期</span>
              </div>
              <div class="stat">
                <span class="stat-value">{{ preview.stats.actualDailyMinutes }}</span>
                <span class="stat-label">日均分钟</span>
              </div>
            </div>
            <div class="window-hint">
              统计窗口 {{ preview.stats.windowStart }} ～ {{ preview.stats.windowEnd }}
              · 样本 {{ preview.stats.sampleDays }} 天 / 有记录 {{ preview.stats.recordDays }} 天
            </div>

            <!-- 差异摘要 -->
            <div class="diff-row">
              <span v-for="d in diffChips" :key="d.key" class="diff-chip" :class="d.cls">
                {{ d.label }} <b>{{ d.value }}</b>
              </span>
            </div>

            <el-alert v-if="preview.warning" type="warning" show-icon :closable="false"
                      :title="preview.warning" style="margin-bottom: 12px" />

            <!-- 目标风险：核心任务延期可能影响目标达成 -->
            <el-alert v-if="preview.goalAtRisk" type="error" show-icon :closable="false"
                      :title="preview.goalRiskText" style="margin-bottom: 12px" />

            <div v-if="preview.overCapacityDays && preview.overCapacityDays.length" class="over-cap">
              <span class="label">超容量日：</span>
              <el-tag v-for="d in preview.overCapacityDays" :key="d" size="small" type="warning"
                      style="margin-right: 6px">{{ d }}</el-tag>
            </div>

            <!-- 优先级 1 未排入 -->
            <template v-if="preview.delayed && preview.delayed.length">
              <div class="section-title">
                未排入任务（{{ preview.delayed.length }} 条，优先级 1 不可裁剪）
              </div>
              <div class="delay-list">
                <div v-for="(d, i) in preview.delayed" :key="d.title + i" class="delay-item">
                  <span class="delay-title">{{ d.title }}</span>
                  <span class="delay-meta">{{ d.subject || '—' }} · P{{ d.priority }} · {{ d.estMinutes }} 分钟</span>
                </div>
              </div>
            </template>

            <!-- 可裁剪项 -->
            <template v-if="preview.cuttable && preview.cuttable.length">
              <div class="section-title">
                可裁剪任务（{{ preview.cuttable.length }} 条，勾选后本次重排不再排入）
              </div>
              <el-checkbox-group v-model="selectedCuts" class="cut-list">
                <el-checkbox v-for="c in preview.cuttable" :key="c.taskId" :value="c.taskId" class="cut-item">
                  <span class="cut-title">{{ c.title }}</span>
                  <span class="cut-meta">P{{ c.priority }} · {{ c.estMinutes }} 分钟</span>
                </el-checkbox>
              </el-checkbox-group>
              <div class="cut-sum">已选 {{ selectedCuts.length }} 条，共 {{ cutMinutes }} 分钟</div>
            </template>

            <!-- 新排期 -->
            <div class="section-title">
              新排期（{{ preview.candidateCount }} 条候选，已排 {{ dispensedCount }} 条）
            </div>
            <div v-if="placementGroups.length" class="placement-list">
              <div v-for="g in placementGroups" :key="g.date" class="day-group">
                <div class="day-head">
                  <span class="day-date">{{ g.date }}</span>
                  <span class="day-sum">{{ g.tasks.length }} 条 · {{ g.minutes }} 分钟</span>
                  <el-tag v-if="g.overCap" size="small" type="warning">超容量</el-tag>
                </div>
                <div v-for="t in g.tasks" :key="t.taskId" class="task-line">
                  <span class="task-title">{{ t.title }}</span>
                  <span class="task-meta">{{ t.subject || '—' }} · P{{ t.priority }} · {{ t.estMinutes }} 分钟</span>
                  <el-tag v-if="t.reason === 'KEPT'" size="small" type="info">保留原日期</el-tag>
                  <el-tag v-else-if="t.reason === 'MOVED'" size="small" type="warning">
                    {{ t.fromDate }} → {{ t.date }}
                  </el-tag>
                  <el-tag v-else-if="t.reason === 'REJOINED'" size="small" type="success">重新加入</el-tag>
                  <el-tag v-else size="small" type="danger">延期</el-tag>
                </div>
              </div>
            </div>
            <el-empty v-else description="当前版本没有需要重排的任务" :image-size="60" />
          </template>
          <el-empty v-else-if="!loading" description="暂无重排数据" :image-size="60" />
        </div>

        <div v-if="preview" class="footer">
          <div v-if="preview.candidateCount === 0" class="apply-summary empty-tip">
            当前没有可重排候选，无法提交
          </div>
          <div v-else class="apply-summary">
            本次将排入 <b>{{ dispensedCount }}</b> 条 ·
            系统自动裁剪 <b>{{ preview.diff?.cut || 0 }}</b> 条 ·
            额外裁剪 <b>{{ selectedCuts.length }}</b> 条 ·
            延期 <b>{{ delayedCount }}</b> 条
          </div>
          <el-alert v-if="zeroPlacement" type="warning" show-icon :closable="false"
                    title="本次 0 条排入：确认后将生成全延期版本，可稍后调整容量/期限再重排"
                    style="margin-bottom: 10px" />
          <div class="footer-row">
            <span class="snapshot">快照 {{ (preview.snapshotHash || '').slice(0, 8) }}</span>
            <div class="footer-actions">
              <el-button :loading="loading" @click="loadPreview">刷新预览</el-button>
              <el-button @click="emit('update:modelValue', false)">取消</el-button>
              <el-button type="primary" :loading="confirming" :disabled="!canConfirm"
                         @click="onConfirm">{{ retryAvailable ? '重试确认' : '确认应用' }}</el-button>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- 版本历史 -->
      <el-tab-pane label="版本历史" name="versions">
        <div v-loading="versionLoading" class="version-body">
          <el-timeline v-if="versions.length">
            <el-timeline-item v-for="v in versions" :key="v.version"
                              :timestamp="formatTime(v.createdAt)" placement="top"
                              :type="v.isCurrent ? 'primary' : 'info'">
              <div class="version-card" :class="{ current: v.isCurrent }">
                <div class="version-head">
                  <span class="version-title">v{{ v.version }}</span>
                  <el-tag v-if="v.isCurrent" size="small" type="primary">当前</el-tag>
                  <span class="version-meta">{{ v.taskCount }} 条任务 · 已完成 {{ v.doneCount }}</span>
                </div>
                <div v-if="v.replanLog" class="version-log">
                  v{{ v.replanLog.fromVersion }} → v{{ v.replanLog.toVersion }}
                  · 窗口 {{ v.replanLog.windowDays }} 天
                  · 完成率 {{ v.replanLog.completionRate == null ? '—' : v.replanLog.completionRate + '%' }}
                  · 延期 {{ v.replanLog.delayedCount }}
                  · 日均 {{ v.replanLog.actualDailyMinutes }} 分钟
                </div>
                <div v-else class="version-log">首次下发版本，无重排留档</div>
              </div>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-else-if="!versionLoading" description="暂无版本记录" :image-size="60" />
        </div>
      </el-tab-pane>
    </el-tabs>
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmReplan, getPlanVersions, previewReplan } from '../../api/plan'

const props = defineProps({
  /** 目标计划（列表行对象，至少含 id/title/status） */
  plan: { type: Object, default: null },
  modelValue: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue', 'updated'])

const tab = ref('preview')
const preview = ref(null)
const versions = ref([])
const selectedCuts = ref([])
const loading = ref(false)
const versionLoading = ref(false)
const confirming = ref(false)
/** 未决确认请求：超时/网络异常时复用同一 payload，后端按 requestId 幂等返回首次结果 */
const pendingPayload = ref(null)

const DISPENSED = 'DISPENSED'

const rateText = computed(() => {
  const rate = preview.value?.stats?.completionRate
  return rate == null ? '暂无到期任务' : `${rate}%`
})

const dispensedCount = computed(() =>
  (preview.value?.placements || []).filter(p => p.status === DISPENSED).length)

/** 门禁只看候选数：候选非空即允许生成全延期版本（G4 口径） */
const canConfirm = computed(() => (preview.value?.candidateCount || 0) > 0)
const retryAvailable = computed(() => !!pendingPayload.value)
const delayedCount = computed(() => (preview.value?.delayed || []).length)
const zeroPlacement = computed(() => canConfirm.value && dispensedCount.value === 0)

const diffChips = computed(() => {
  const d = preview.value?.diff
  if (!d) return []
  return [
    { key: 'kept', label: '保留原日期', value: d.keptDate, cls: '' },
    { key: 'moved', label: '移动', value: d.moved, cls: '' },
    { key: 'rejoined', label: '重新加入', value: d.rejoined, cls: 'good' },
    { key: 'cut', label: '建议裁剪', value: d.cut, cls: d.cut ? 'warn' : '' },
    { key: 'delayed', label: '延期', value: d.delayed, cls: d.delayed ? 'warn' : '' },
    { key: 'doneKept', label: '已完成保留', value: d.doneKept, cls: '' },
    { key: 'skipped', label: '已跳过', value: d.skipped, cls: '' }
  ]
})

/** 新排期按日期分组，便于核对每日负荷 */
const placementGroups = computed(() => {
  const groups = new Map()
  const overCap = new Set(preview.value?.overCapacityDays || [])
  ;(preview.value?.placements || []).forEach(p => {
    if (!groups.has(p.date)) {
      groups.set(p.date, { date: p.date, tasks: [], minutes: 0, overCap: overCap.has(p.date) })
    }
    const g = groups.get(p.date)
    g.tasks.push(p)
    g.minutes += p.estMinutes || 0
  })
  return [...groups.values()].sort((a, b) => (a.date < b.date ? -1 : 1))
})

const cutMinutes = computed(() => {
  const list = preview.value?.cuttable || []
  return list.filter(c => selectedCuts.value.includes(c.taskId))
    .reduce((sum, c) => sum + (c.estMinutes || 0), 0)
})

const formatTime = t => (t ? String(t).replace('T', ' ').slice(0, 16) : '—')

const loadPreview = async () => {
  if (!props.plan?.id) return
  loading.value = true
  try {
    preview.value = await previewReplan(props.plan.id)
    selectedCuts.value = []
    pendingPayload.value = null
  } catch {
    preview.value = null
  } finally {
    loading.value = false
  }
}

const loadVersions = async () => {
  if (!props.plan?.id) return
  versionLoading.value = true
  try {
    const list = await getPlanVersions(props.plan.id)
    // 新版本在前，当前版本高亮
    versions.value = [...(list || [])].sort((a, b) => b.version - a.version)
  } catch {
    versions.value = []
  } finally {
    versionLoading.value = false
  }
}

const loadAll = () => {
  loadPreview()
  loadVersions()
}

const newRequestId = () => {
  try {
    return crypto.randomUUID()
  } catch {
    return `replan-${props.plan.id}-${Date.now()}`
  }
}

/** 以当前预览快照与勾选集构造一次提交 payload */
const payloadOf = () => ({
  requestId: newRequestId(),
  baseVersion: preview.value.baseVersion,
  snapshotHash: preview.value.snapshotHash,
  cutTaskIds: [...selectedCuts.value]
})

const onConfirm = async () => {
  if (!preview.value) return
  confirming.value = true
  // 有未决请求时原样复用，交给后端 requestId 幂等返回首次结果
  const payload = pendingPayload.value || payloadOf()
  pendingPayload.value = payload
  try {
    const res = await confirmReplan(props.plan.id, payload)
    pendingPayload.value = null
    if (res.isNew === false) {
      ElMessage.info('该重排请求已应用过，未重复生成版本')
    } else {
      ElMessage.success(`已应用 v${res.fromVersion} → v${res.newVersion}：排入 ${res.dispensedCount}、裁剪 ${res.cutCount}、延期 ${res.delayedCount}`)
    }
    emit('updated')
    emit('update:modelValue', false)
  } catch (err) {
    const status = err.response?.status
    if (status === 409) {
      // 快照 CAS 冲突：重新拉取预览与版本，清空勾选与未决请求
      pendingPayload.value = null
      ElMessage.warning(err.response.data?.message || '计划已变化，已为你刷新预览')
      await loadAll()
    } else if (!err.response || status >= 500) {
      // 结果未知（超时/网络中断/服务端 5xx）：保留 payload，重试走同一 requestId
      ElMessage.warning('请求结果未知，请点「重试确认」复用同一请求，避免重复提交')
    } else {
      pendingPayload.value = null
      ElMessage.error(err.response?.data?.message || '重排失败，请稍后重试')
    }
  } finally {
    confirming.value = false
  }
}

// 勾选集变化视为新的提交意图，丢弃未决 payload，避免用旧裁剪集重试
watch(selectedCuts, () => {
  pendingPayload.value = null
}, { deep: true })

watch(() => props.modelValue, open => {
  if (open) {
    tab.value = 'preview'
    pendingPayload.value = null
    loadAll()
  }
})
</script>

<style scoped>
.drawer-header { display: flex; align-items: center; gap: 8px; font-weight: 600; }
.preview-body { min-height: 200px; }
.stats { display: flex; gap: 10px; }
.stat {
  flex: 1;
  padding: 14px 8px;
  border-radius: 8px;
  background: #f5f7fa;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.stat.warn { background: #fdf6ec; }
.stat-value { font-size: 22px; font-weight: 600; color: #303133; }
.stat.warn .stat-value { color: #e6a23c; }
.stat-label { font-size: 12px; color: #909399; }
.window-hint { margin-top: 8px; font-size: 12px; color: #909399; }
.diff-row { margin: 14px 0; display: flex; flex-wrap: wrap; gap: 6px; }
.diff-chip {
  padding: 3px 10px;
  border-radius: 12px;
  background: #f4f4f5;
  font-size: 12px;
  color: #606266;
}
.diff-chip b { color: #303133; }
.diff-chip.good { background: #f0f9eb; }
.diff-chip.good b { color: #67c23a; }
.diff-chip.warn { background: #fdf6ec; }
.diff-chip.warn b { color: #e6a23c; }
.over-cap { margin-bottom: 12px; font-size: 12px; color: #606266; }
.label { margin-right: 6px; }
.section-title { margin: 16px 0 8px; font-size: 14px; font-weight: 600; color: #303133; }
.delay-list { border-radius: 6px; background: #fef0f0; padding: 6px 10px; }
.delay-item { display: flex; justify-content: space-between; padding: 5px 0; font-size: 13px; }
.delay-title { color: #303133; }
.delay-meta { color: #909399; font-size: 12px; }
.cut-list { display: flex; flex-direction: column; gap: 2px; }
.cut-item { width: 100%; margin-right: 0; }
.cut-title { color: #303133; }
.cut-meta { margin-left: 8px; font-size: 12px; color: #909399; }
.cut-sum { margin-top: 6px; font-size: 12px; color: #909399; }
.placement-list { max-height: 400px; overflow-y: auto; border: 1px solid #ebeef5; border-radius: 6px; }
.day-group + .day-group { border-top: 1px solid #ebeef5; }
.day-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  background: #fafafa;
  font-size: 13px;
}
.day-date { font-weight: 600; color: #303133; }
.day-sum { color: #909399; font-size: 12px; }
.task-line {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  font-size: 13px;
}
.task-title { flex: 1; color: #303133; }
.task-meta { color: #909399; font-size: 12px; }
.footer {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px solid #ebeef5;
}
.apply-summary { font-size: 12px; color: #606266; }
.apply-summary b { color: #303133; }
.apply-summary.empty-tip { color: #909399; }
.footer-row { display: flex; align-items: center; justify-content: space-between; }
.snapshot { font-size: 12px; color: #909399; }
.footer-actions { display: flex; gap: 8px; }
.version-body { min-height: 120px; }
.version-card {
  padding: 10px 12px;
  border-radius: 6px;
  background: #f5f7fa;
}
.version-card.current { background: #ecf5ff; }
.version-head { display: flex; align-items: center; gap: 8px; }
.version-title { font-weight: 600; color: #303133; }
.version-meta { font-size: 12px; color: #909399; }
.version-log { margin-top: 6px; font-size: 12px; color: #606266; }
</style>
