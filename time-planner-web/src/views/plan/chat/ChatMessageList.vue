<template>
  <div ref="viewport" class="msg-viewport" @scroll="onScroll">
    <div class="msg-inner">
      <div v-if="dateLabel" class="date-sep">{{ dateLabel }}</div>

      <div v-for="msg in messages" :key="msg.id" class="row" :class="{ user: msg.role === 'USER' }">
        <div v-if="msg.role !== 'USER'" class="avatar">✦</div>
        <div class="bubble-wrap">
          <div class="bubble" :class="{ failed: msg._failed }">
            <p class="text">{{ msg.content }}</p>

            <!-- 历史只读回显：只显示“当时选了什么”，绝不重放可交互控件 -->
            <div v-if="msg.meta && msg.meta.display" class="readonly">
              <span class="ro-chip">{{ msg.meta.display }}</span>
            </div>
          </div>

          <!-- 交互控件槽：内嵌在最后一条 agent 消息里（学段输入、目标卡片、科目确认等都在对话流里） -->
          <div v-if="isInteractive(msg)" class="interactive-zone">
            <slot name="interactive" />
          </div>

          <div v-if="msg._failed" class="fail-bar">
            <span>发送未成功</span>
            <el-button link type="primary" size="small" @click="$emit('retry')">重发</el-button>
          </div>
          <div v-else-if="msg._pending" class="pending-bar">发送中…</div>
        </div>
        <div v-if="msg.role === 'USER'" class="avatar me">{{ meLetter }}</div>
      </div>

      <!-- 请求在途：末尾骨架气泡，让“正在整理”有明确载体 -->
      <div v-if="pending" class="row">
        <div class="avatar">✦</div>
        <div class="bubble typing">
          <span class="dot" /><span class="dot" /><span class="dot" />
          <em>正在整理…</em>
        </div>
      </div>
    </div>

    <transition name="fade">
      <button v-if="!atBottom" class="jump" @click="scrollToBottom(true)">有新内容 ↓</button>
    </transition>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useUserStore } from '../../../stores/user'

const props = defineProps({
  messages: { type: Array, default: () => [] },
  pending: { type: Boolean, default: false }
})
defineEmits(['retry'])

const store = useUserStore()
const viewport = ref(null)
const atBottom = ref(true)

const meLetter = computed(() => (store.nickname || '我').slice(0, 1))

/** 交互控件槽：只有最后一条非 pending / 非 failed 的 agent 消息才挂载 */
const isInteractive = (msg) => {
  if (!msg || msg.role !== 'AGENT') return false
  if (msg._pending || msg._failed) return false
  const last = props.messages[props.messages.length - 1]
  return last && last.id === msg.id
}

/** 时间分隔：当天显示“今天 HH:mm”，跨天显示完整日期 */
const dateLabel = computed(() => {
  const first = props.messages.find(m => m.createdAt)
  if (!first) return ''
  const date = new Date(first.createdAt)
  if (Number.isNaN(date.getTime())) return ''
  const hh = String(date.getHours()).padStart(2, '0')
  const mm = String(date.getMinutes()).padStart(2, '0')
  const isToday = new Date().toDateString() === date.toDateString()
  return isToday
    ? `今天 ${hh}:${mm}`
    : `${date.getFullYear()}年${date.getMonth() + 1}月${date.getDate()}日 ${hh}:${mm}`
})

const onScroll = () => {
  const el = viewport.value
  if (!el) return
  atBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 70
}

const scrollToBottom = (smooth = false) => {
  const el = viewport.value
  if (!el) return
  el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
  atBottom.value = true
}

watch(
  () => [props.messages.length, props.pending],
  async () => {
    if (!atBottom.value) return // 用户上滚看历史时不抢滚动
    await nextTick()
    scrollToBottom(true)
  }
)

onMounted(async () => {
  await nextTick()
  scrollToBottom()
})

defineExpose({ scrollToBottom })
</script>

<style scoped>
.msg-viewport {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 22px 24px 26px;
  scroll-behavior: smooth;
}
.msg-inner { max-width: 720px; margin: 0 auto; }

.date-sep {
  text-align: center;
  color: var(--pc-muted-weak, #a0a9b5);
  font-size: 12px;
  margin-bottom: 20px;
}

.row { display: flex; gap: 10px; margin: 14px 0; align-items: flex-start; }
.row.user { justify-content: flex-end; }

.avatar {
  width: 32px; height: 32px; flex: none;
  border-radius: 10px;
  background: #eaf3ff; color: #3985d6;
  display: grid; place-items: center;
  font-weight: 700; font-size: 14px;
}
.avatar.me { background: #edf1f5; color: #758499; }

.bubble-wrap { max-width: 80%; display: flex; flex-direction: column; align-items: flex-start; }
.row.user .bubble-wrap { align-items: flex-end; }

.bubble {
  background: #f5f7fa;
  border-radius: 4px 12px 12px 12px;
  padding: 11px 15px;
  line-height: 1.7;
  color: var(--pc-text, #263445);
  word-break: break-word;
}
.row.user .bubble {
  background: #3a7dc4; /* 原型 #428bd5 对白字对比度不足，按 §1.3 提到 AA */
  color: #fff;
  border-radius: 12px 4px 12px 12px;
}
.bubble.failed { outline: 1px solid #f0a020; }

.text { margin: 0; white-space: pre-wrap; }

.readonly { margin-top: 9px; display: flex; flex-wrap: wrap; gap: 6px; }
.ro-chip {
  font-size: 12px;
  color: #5b6b7f;
  background: #fff;
  border: 1px solid #dfe6ee;
  border-radius: 7px;
  padding: 4px 9px;
}

.pending-bar, .fail-bar {
  margin-top: 4px;
  font-size: 11px;
  color: #a0a9b5;
  display: flex; align-items: center; gap: 4px;
}
.fail-bar { color: #d98b2b; }

.typing { display: flex; align-items: center; gap: 4px; color: #8a96a6; font-size: 12px; }
.typing em { font-style: normal; margin-left: 4px; }
.typing .dot {
  width: 5px; height: 5px; border-radius: 50%;
  background: #b9c3cf;
  animation: blink 1.2s infinite ease-in-out;
}
.typing .dot:nth-child(2) { animation-delay: .16s; }
.typing .dot:nth-child(3) { animation-delay: .32s; }
@keyframes blink { 0%, 80%, 100% { opacity: .3; } 40% { opacity: 1; } }

/* 交互控件内嵌区：紧贴气泡，有自己的上边距，不悬浮 */
.interactive-zone {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed #dde4ee;
  max-width: 620px;
}

.interactive-zone :deep(.stage-control .chips),
.interactive-zone :deep(.goal-type-choice) {
  margin-top: 0;
}

.jump {
  position: sticky;
  bottom: 8px;
  left: 50%;
  transform: translateX(-50%);
  border: 1px solid var(--pc-border, #e8edf2);
  background: #fff;
  color: #438bd5;
  border-radius: 16px;
  font-size: 12px;
  padding: 5px 12px;
  cursor: pointer;
  box-shadow: 0 3px 10px rgba(39, 56, 74, .1);
}
.fade-enter-active, .fade-leave-active { transition: opacity .2s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>
