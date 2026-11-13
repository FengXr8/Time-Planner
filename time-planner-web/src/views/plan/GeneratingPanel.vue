<template>
  <el-card class="generating-panel">
    <div v-if="!failed" class="generating">
      <el-icon class="is-loading" :size="28"><Loading /></el-icon>
      <p>计划生成中（{{ seconds }}s）…生成完成后自动进入预览</p>
      <p class="tip">LLM 生成通常需要 10~90 秒；离线规则模式下 2 秒内完成</p>
      <p v-if="slow" class="tip">生成耗时超出预期，任务仍在后台执行，轮询已放慢，请保持页面打开</p>
    </div>
    <el-result v-else icon="error" title="计划生成失败" sub-title="生成服务暂不可用，你可以重新发起生成">
      <template #extra>
        <el-button type="primary" @click="$emit('retry')">重新创建</el-button>
        <el-button @click="$emit('back')">返回列表</el-button>
      </template>
    </el-result>
  </el-card>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getPlan } from '../../api/plan'

const props = defineProps({ planId: { type: Number, required: true } })
const emit = defineEmits(['done', 'retry', 'back'])

const FAST_INTERVAL = 2000
const SLOW_INTERVAL = 5000
const FAST_WINDOW_MS = 120000        // 前 2 分钟快轮询，覆盖绝大多数任务
const MAX_WAIT_MS = 15 * 60 * 1000   // 与后端 generation-timeout-minutes=15 对齐

const seconds = ref(0)
const failed = ref(false)
const slow = ref(false)
let timer = null
let startedAt = 0

const tick = async () => {
  seconds.value = Math.floor((Date.now() - startedAt) / 1000)
  try {
    const plan = await getPlan(props.planId)
    if (plan.status === 'DRAFT') {
      stop()
      emit('done', plan)
      return
    }
    if (plan.status === 'FAILED') {
      stop()
      failed.value = true
      return
    }
  } catch (e) {
    // 单次轮询失败不算失败，继续等（网络抖动容错）
  }
  if (Date.now() - startedAt >= MAX_WAIT_MS) {
    stop()
    ElMessage.warning('等待超时，请稍后在列表中查看生成结果')
    emit('back')
    return
  }
  slow.value = Date.now() - startedAt >= FAST_WINDOW_MS
  timer = setTimeout(tick, slow.value ? SLOW_INTERVAL : FAST_INTERVAL)
}

const stop = () => { if (timer) { clearTimeout(timer); timer = null } }

onMounted(() => {
  startedAt = Date.now()
  timer = setTimeout(tick, FAST_INTERVAL)
})
onBeforeUnmount(stop)
</script>

<style scoped>
.generating {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 48px 0;
  color: #606266;
}
.generating .tip { color: #909399; font-size: 13px; }
</style>
