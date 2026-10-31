<template>
  <div class="plan-progress">
    <div class="head">
      <span class="title">{{ plan.title }}</span>
      <el-tag size="small" type="info">{{ statusText(plan.status) }}</el-tag>
    </div>

    <div v-loading="loading" style="min-height: 80px">
      <template v-if="progress">
        <div class="stats">
          <div class="rate">
            <span class="rate-value">{{ progress.completionRate }}%</span>
            <span class="rate-label">完成率</span>
          </div>
          <div class="grid">
            <div class="item">总任务 <b>{{ progress.totalTasks }}</b></div>
            <div class="item">已下发 <b>{{ progress.dispensedCount }}</b></div>
            <div class="item">已完成 <b>{{ progress.doneCount }}</b></div>
            <div class="item" :class="{ warn: progress.delayedCount > 0 }">延期 <b>{{ progress.delayedCount }}</b></div>
            <div class="item">待排 <b>{{ progress.pendingCount }}</b></div>
          </div>
        </div>
        <div v-if="progress.firstDate" class="range">
          排期：{{ progress.firstDate }} ～ {{ progress.lastDate }}
        </div>
        <div class="actions">
          <el-button size="small" type="primary" plain @click="goDaily">去每日清单</el-button>
        </div>
      </template>
      <el-empty v-else-if="!loading" description="暂无进度数据" :image-size="60" />
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getPlanProgress } from '../../api/plan'

const props = defineProps({
  plan: { type: Object, required: true }
})

const STATUS_TEXT = {
  DRAFT: '草稿', CONFIRMED: '已确认', PAUSED: '已暂停',
  COMPLETED: '已完成', FAILED: '生成失败', GENERATING: '生成中'
}
const statusText = s => STATUS_TEXT[s] || s

const router = useRouter()
const progress = ref(null)
const loading = ref(false)

const load = async () => {
  loading.value = true
  try {
    progress.value = await getPlanProgress(props.plan.id)
  } catch {
    progress.value = null
  } finally {
    loading.value = false
  }
}

const goDaily = () => {
  const query = progress.value?.firstDate ? { date: progress.value.firstDate } : {}
  router.push({ name: 'daily-task', query })
}

onMounted(load)
</script>

<style scoped>
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.title { font-weight: 600; color: #303133; }
.stats { display: flex; gap: 16px; align-items: stretch; }
.rate {
  width: 96px;
  border-radius: 8px;
  background: #f5f7fa;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.rate-value { font-size: 24px; font-weight: 600; color: #303133; }
.rate-label { font-size: 12px; color: #909399; }
.grid {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
  font-size: 13px;
  color: #606266;
}
.item { padding: 8px 10px; border-radius: 6px; background: #f5f7fa; }
.item b { color: #303133; margin-left: 4px; }
.item.warn b { color: #e6a23c; }
.range { margin-top: 12px; font-size: 13px; color: #606266; }
.actions { margin-top: 14px; }
</style>
