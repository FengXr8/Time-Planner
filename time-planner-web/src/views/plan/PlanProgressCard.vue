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
            <div class="item">
              总任务 <b>{{ progress.totalTasks }}</b>
              <span v-if="progress.reviewTaskCount" class="sub">含复习 {{ progress.reviewTaskCount }}</span>
            </div>
            <div class="item">
              已下发 <b>{{ progress.dispensedCount }}</b>
              <span v-if="progress.dispensedCount" class="sub">
                新知 {{ progress.newDispensedCount }} / 复习 {{ progress.reviewDispensedCount }}
              </span>
            </div>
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
          <el-button v-if="canRedispatch" size="small" type="warning" plain @click="openAdjust">
            调整并重新排期
          </el-button>
        </div>
        <div v-if="canRedispatch" class="tip">
          有 {{ progress.delayedCount }} 个任务装不进截止日：延长截止日期或提高每周投入后重新排期。
        </div>
      </template>
      <el-empty v-else-if="!loading" description="暂无进度数据" :image-size="60" />
    </div>

    <!-- 调整参数 + 重新排期（PAUSED 调用隐含恢复） -->
    <el-dialog v-model="adjustDialog" title="调整并重新排期" width="420px">
      <el-form label-width="88px">
        <el-form-item label="截止日期">
          <el-date-picker v-model="form.deadline" type="date" value-format="YYYY-MM-DD"
                          :disabled-date="isPastDate" style="width: 100%" />
        </el-form-item>
        <el-form-item label="每周投入">
          <el-input-number v-model="form.weeklyHours" :min="0.5" :max="70" :step="0.5"
                           controls-position="right" style="width: 160px" />
          <span class="unit">小时</span>
        </el-form-item>
      </el-form>
      <div class="hint">
        {{ plan.status === 'PAUSED'
          ? '该计划处于暂停状态，重新排期会同时恢复计划并补回未来清单。'
          : '调整后会把延期任务放回待排并重新装填，已下发的任务不受影响。' }}
      </div>
      <template #footer>
        <el-button @click="adjustDialog = false">取消</el-button>
        <el-button type="primary" :loading="redispatching" @click="submitAdjust">保存并重排</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getPlanProgress, redispatchPlan, updatePlanParams } from '../../api/plan'

const props = defineProps({
  plan: { type: Object, required: true }
})
const emit = defineEmits(['updated'])

const STATUS_TEXT = {
  DRAFT: '草稿', CONFIRMED: '已确认', PAUSED: '已暂停',
  COMPLETED: '已完成', FAILED: '生成失败', GENERATING: '生成中'
}
const statusText = s => STATUS_TEXT[s] || s

const router = useRouter()
const progress = ref(null)
const loading = ref(false)
const adjustDialog = ref(false)
const redispatching = ref(false)
const form = reactive({ deadline: '', weeklyHours: 10 })

const canRedispatch = computed(() => !!progress.value && progress.value.delayedCount > 0
  && ['CONFIRMED', 'PAUSED'].includes(props.plan.status))

const isPastDate = d => {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return d.getTime() <= today.getTime()
}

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

const openAdjust = () => {
  form.deadline = props.plan.deadline || ''
  form.weeklyHours = Number(props.plan.weeklyHours ?? 10)
  adjustDialog.value = true
}

const submitAdjust = async () => {
  if (!form.deadline) {
    ElMessage.warning('请填写截止日期')
    return
  }
  redispatching.value = true
  try {
    await updatePlanParams(props.plan.id, { deadline: form.deadline, weeklyHours: form.weeklyHours })
    const result = await redispatchPlan(props.plan.id)
    ElMessage.success(`已重新排期：排入 ${result.dispensedCount} 条，复习 ${result.reviewCount} 条`)
    adjustDialog.value = false
    await load()
    emit('updated')
  } catch {
    /* 拦截器已提示 */
  } finally {
    redispatching.value = false
  }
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
.sub { display: block; margin-top: 2px; font-size: 12px; color: #909399; }
.range { margin-top: 12px; font-size: 13px; color: #606266; }
.actions { margin-top: 14px; }
.tip { margin-top: 8px; font-size: 12px; color: #e6a23c; line-height: 1.5; }
.hint { margin-top: 4px; font-size: 12px; color: #909399; line-height: 1.6; }
.unit { margin-left: 8px; color: #909399; }
</style>
