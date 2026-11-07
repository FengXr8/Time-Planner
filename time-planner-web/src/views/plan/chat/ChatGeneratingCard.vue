<template>
  <section class="gen-card">
    <!-- 失败：复用同一 planId 重试，不新增计划 -->
    <div v-if="failed" class="gen-failed">
      <el-icon :size="26" color="#e6a23c"><WarningFilled /></el-icon>
      <h4>计划生成失败</h4>
      <p class="muted">已填写的内容不会丢失，重新生成会复用这一次的填写结果。</p>
      <div class="gen-actions">
        <el-button type="primary" :loading="busy" @click="$emit('retry')">重新生成</el-button>
        <el-button @click="$emit('back')">返回计划列表</el-button>
      </div>
    </div>

    <!-- 生成中：120s 后只降级提示，不判失败（后端合法生成链最长约 14 分钟） -->
    <div v-else class="gen-running">
      <el-icon class="is-loading" :size="26" color="#438bd5"><Loading /></el-icon>
      <h4>{{ slowPoll ? '仍在生成中' : '正在生成计划…' }}</h4>
      <p class="muted">
        {{ slowPoll ? '可以先离开本页，稍后在计划列表里查看结果。' : `已等待 ${elapsed}s，生成完成后会自动进入预览。` }}
      </p>
      <p class="tip">LLM 生成通常 10~60 秒；离线规则模式 2 秒内完成。等待较久时轮询会自动放慢，不会重复提交。</p>
      <div class="gen-actions">
        <el-button :loading="refreshing" @click="onRefresh">刷新状态</el-button>
        <el-button text @click="$emit('back')">先去列表</el-button>
      </div>
    </div>
  </section>
</template>

<script setup>
import { ref } from 'vue'

defineProps({
  failed: { type: Boolean, default: false },
  slowPoll: { type: Boolean, default: false },
  elapsed: { type: Number, default: 0 },
  busy: { type: Boolean, default: false }
})
const emit = defineEmits(['retry', 'refresh', 'back'])

const refreshing = ref(false)
const onRefresh = async () => {
  refreshing.value = true
  try {
    emit('refresh')
  } finally {
    // 交给父级轮询收敛；这里只做 600ms 的按压反馈
    setTimeout(() => { refreshing.value = false }, 600)
  }
}
</script>

<style scoped>
.gen-card {
  background: #fff;
  border: 1px solid var(--pc-border, #e8edf2);
  border-radius: 12px;
  box-shadow: 0 4px 16px rgba(39, 56, 74, .03);
  padding: 34px 26px;
  display: flex;
  justify-content: center;
}
.gen-running, .gen-failed {
  display: flex; flex-direction: column; align-items: center;
  text-align: center; max-width: 460px; gap: 6px;
}
.gen-running h4, .gen-failed h4 { margin: 8px 0 0; font-size: 16px; color: #263445; }
.muted { margin: 0; color: #8a96a6; font-size: 13px; line-height: 1.7; }
.tip { margin: 6px 0 0; color: #a0a9b5; font-size: 12px; line-height: 1.6; }
.gen-actions { margin-top: 16px; display: flex; gap: 8px; }
</style>
