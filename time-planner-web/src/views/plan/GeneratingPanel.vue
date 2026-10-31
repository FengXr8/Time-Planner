<template>
  <el-card class="generating-panel">
    <div v-if="!failed" class="generating">
      <el-icon class="is-loading" :size="28"><Loading /></el-icon>
      <p>计划生成中（{{ seconds }}s）…生成完成后自动进入预览</p>
      <p class="tip">LLM 生成通常需要 10~60 秒；离线规则模式下 2 秒内完成</p>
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

const POLL_INTERVAL = 2000
const MAX_POLLS = 60   // 上限 60 次 × 2s = 120s，覆盖后端 90s 墙钟超时 + RULE 降级耗时

const seconds = ref(0)
const failed = ref(false)
let timer = null
let polls = 0

const tick = async () => {
  polls++
  seconds.value += POLL_INTERVAL / 1000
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
  if (polls >= MAX_POLLS) {
    stop()
    ElMessage.warning('等待超时，请稍后在列表中查看生成结果')
    emit('back')
  }
}

const stop = () => { if (timer) { clearInterval(timer); timer = null } }

onMounted(() => { timer = setInterval(tick, POLL_INTERVAL) })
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
