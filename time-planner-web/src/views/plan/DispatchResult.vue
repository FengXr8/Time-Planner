<template>
  <div class="dispatch-result">
    <el-card>
      <template #header>
        <div class="header">
          <span>{{ plan.title }} · 下发结果</span>
          <el-tag v-if="result.isNew === false" size="small" type="info">该计划已下发过，以下为当前统计</el-tag>
          <el-tag v-else size="small" type="success">下发成功</el-tag>
        </div>
      </template>

      <el-alert v-if="result.dispensedCount === 0" type="error" show-icon :closable="false"
                title="当前容量下无法排入任何任务，请延长截止日期或提高每周可投入时间" style="margin-bottom: 12px" />
      <el-alert v-if="result.capacityWarning" type="warning" show-icon :closable="false"
                :title="result.capacityWarning" style="margin-bottom: 12px" />

      <div class="stats">
        <div class="stat">
          <span class="stat-value">{{ result.dispensedCount }}</span>
          <span class="stat-label">条任务排入</span>
        </div>
        <div class="stat">
          <span class="stat-value">{{ result.reviewCount }}</span>
          <span class="stat-label">条复习生成</span>
        </div>
        <div class="stat" :class="{ warn: result.delayedCount > 0 }">
          <span class="stat-value">{{ result.delayedCount }}</span>
          <span class="stat-label">条延期</span>
        </div>
        <div class="stat">
          <span class="stat-value">{{ result.soloCount }}</span>
          <span class="stat-label">条空日独占</span>
        </div>
      </div>

      <div v-if="result.firstDate && result.lastDate" class="range">
        排入区间：首日 {{ result.firstDate }} ～ 末日 {{ result.lastDate }}
        <span v-if="plan.deadline">（截止日 {{ plan.deadline }}）</span>
      </div>

      <!-- 负荷热力条（由发放预览/进度数据驱动，E5 起接入） -->
      <div v-if="preview && preview.days && preview.days.length" class="heat-section">
        <div class="section-title">每日负荷预览</div>
        <LoadHeatBar :days="preview.days" />
      </div>

      <div v-if="result.delayedTasks && result.delayedTasks.length" class="delayed-section">
        <div class="section-title">
          延期任务（{{ result.delayedTasks.length }} 条，截止日前装不下，建议延长截止日）
        </div>
        <el-table :data="result.delayedTasks" size="small" max-height="320">
          <el-table-column prop="title" label="任务" min-width="220" />
          <el-table-column prop="subject" label="科目" width="140" />
          <el-table-column label="预估" width="100">
            <template #default="{ row }">{{ row.estMinutes ? row.estMinutes + ' 分钟' : '—' }}</template>
          </el-table-column>
          <el-table-column label="优先级" width="90">
            <template #default="{ row }">{{ priorityText(row.priority) }}</template>
          </el-table-column>
        </el-table>
      </div>

      <div class="footer">
        <el-button @click="$emit('back')">返回计划列表</el-button>
        <el-button type="primary" @click="goToday">去每日清单</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'
import LoadHeatBar from './LoadHeatBar.vue'

const props = defineProps({
  plan: { type: Object, required: true },
  result: { type: Object, required: true },
  /** 负荷预览（可选，来自 dispatch-preview） */
  preview: { type: Object, default: null }
})
const emit = defineEmits(['back'])

const PRIORITY_TEXT = { 1: '核心', 2: '重要', 3: '可选' }
const priorityText = p => PRIORITY_TEXT[p] || '—'

const router = useRouter()
const goToday = () => {
  const query = props.result.firstDate ? { date: props.result.firstDate } : {}
  router.push({ name: 'daily-task', query })
}
</script>

<style scoped>
.header { display: flex; justify-content: space-between; align-items: center; }
.stats { display: flex; gap: 12px; }
.stat {
  flex: 1;
  padding: 16px;
  border-radius: 8px;
  background: #f5f7fa;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.stat.warn { background: #fdf6ec; }
.stat-value { font-size: 26px; font-weight: 600; color: #303133; }
.stat.warn .stat-value { color: #e6a23c; }
.stat-label { font-size: 13px; color: #909399; }
.range { margin-top: 12px; font-size: 13px; color: #606266; }
.section-title { margin: 18px 0 8px; font-size: 14px; font-weight: 600; color: #303133; }
.footer { display: flex; justify-content: flex-end; gap: 8px; margin-top: 20px; }
</style>
