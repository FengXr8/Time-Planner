<template>
  <div v-loading="loading" class="chat-page">
    <!-- 页面头：标题 + 保存状态（生成中/已结束） -->
    <header class="chat-page-head">
      <div>
        <h1>{{ UI_TEXT.pageTitle }}</h1>
        <p class="sub">{{ UI_TEXT.pageSubtitle }}</p>
      </div>
      <div class="head-right">
        <span class="badge" :class="badgeClass">{{ badgeText }}</span>
        <el-button class="mobile-only" size="small" @click="drawer = true">查看进度</el-button>
      </div>
    </header>

    <!-- 降级：LLM 理解连续失败时给明确出口 -->
    <div v-if="snap.degraded" class="notice warn">
      <span>智能理解暂时不可用，你可以继续用上面的选项完成，或改用简化表单。</span>
      <el-button link type="primary" size="small" @click="toForm">切换表单</el-button>
    </div>

    <!-- 已结束：只读，仅保留历史 -->
    <div v-if="readonly" class="notice muted-bar">
      <span>{{ UI_TEXT.closedHint }}</span>
      <el-button link type="primary" size="small" @click="onNew">新建对话</el-button>
    </div>

    <!-- 预览 / 下发：占满整行，避免把宽表格塞进对话卡 -->
    <div v-if="mode === 'PREVIEW' || mode === 'DISPATCH'" class="wide-panel">
      <PlanPreviewStep
        v-if="mode === 'PREVIEW' && plan"
        :plan="plan"
        :auto-confirm="false"
        @saved="toList"
        @back="toList"
        @dispatched="onDispatched"
      />
      <DispatchResult
        v-else-if="mode === 'DISPATCH' && plan && dispatchResult"
        :plan="plan"
        :result="dispatchResult"
        @back="toList"
      />
      <!-- 演示模式没有真实 planId：不伪造计划树去骗预览页，明确告知链路边界 -->
      <section v-else class="mock-done">
        <el-icon :size="26" color="#48a26b"><CircleCheckFilled /></el-icon>
        <h4>演示模式：7 步收集已走完</h4>
        <p class="muted">
          目标类型、科目、日期、每周投入、基础水平都已收集。真实计划需要后端
          <code>POST /plan-chat/sessions/{id}/generate</code> 才会生成，这里不做伪造。
        </p>
        <div class="mock-actions">
          <el-button type="primary" @click="onNew">再走一遍</el-button>
          <el-button @click="toList">去计划列表</el-button>
        </div>
      </section>
    </div>

    <div v-else class="chat-grid">
      <section class="chat-card">
        <div class="chat-head">
          <b>{{ UI_TEXT.assistantName }}</b>
          <span class="head-actions">
            <a @click="onNew">{{ UI_TEXT.newSession }}</a>
            <i>·</i>
            <a @click="onClose">{{ UI_TEXT.closeSession }}</a>
          </span>
        </div>

        <ChatMessageList
          :messages="snap.messages"
          :pending="sending"
          @retry="retrySend"
        >
          <!-- 交互控件内嵌在最后一条 agent 消息里：目标卡片、学段输入、科目确认 → 全部进对话流 -->
          <template #interactive>
            <StageControl
              :view="snap.view"
              :slots="snap.slots"
              :stage="snap.stage"
              :busy="busy"
              :pending-confirm="snap.pendingConfirm"
              :missing="missing"
              @confirm="confirm"
              @send="send"
              @generate="generate"
            />
          </template>
        </ChatMessageList>

        <!-- 生成态：对话历史保留在上方，下方换成生成卡，不新开页面 -->
        <ChatGeneratingCard
          v-if="mode === 'POLLING' || mode === 'RETRY'"
          :failed="mode === 'RETRY'"
          :slow-poll="slowPoll"
          :elapsed="elapsed"
          :busy="busy"
          @retry="generate"
          @refresh="refreshStatus"
          @back="toList"
        />

        <ChatComposer
            :mode="composer"
            :placeholder="placeholder"
            :max-length="maxLength"
            :disabled="sending || snap.stage === 'SUBJECT_INFER'"
            :hint="UI_TEXT.composerHint"
            :locked-text="UI_TEXT.lockedHint"
            :example="example"
            @send="send"
          />
      </section>

      <aside class="chat-side">
        <ChatProgressPanel :stage="snap.stage" :slots="snap.slots" @to-form="toForm" @close="onClose" />
      </aside>
    </div>

    <!-- 小屏右栏隐藏后，用抽屉保住“进度与已填信息”的可达性 -->
    <el-drawer v-model="drawer" title="创建进度" size="86%">
      <ChatProgressPanel :stage="snap.stage" :slots="snap.slots" @to-form="toForm" @close="onClose" />
    </el-drawer>

    <!-- 未结束会话已达上限：必须给出可操作出路，否则用户被自己卡住 -->
    <el-dialog v-model="conflictVisible" title="还有未结束的对话" width="460px">
      <p class="muted">同时最多保留 3 个未结束的对话，先继续其中一个，或结束掉不再需要的。</p>
      <div v-for="item in conflictList" :key="sidOf(item)" class="conflict-row">
        <div class="cr-main">
          <b>{{ item.title || `对话 #${sidOf(item)}` }}</b>
          <small>第 {{ stepOf(item) }} 步 / 7 · {{ statusTextOf(item) }}</small>
        </div>
        <el-button link type="primary" size="small" @click="resume(item)">继续</el-button>
      </div>
      <template #footer>
        <el-button @click="conflictVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useChatSession } from './chat/useChatSession'
import { currentStep, EXAMPLES, UI_TEXT } from './chat/chatText'
import ChatMessageList from './chat/ChatMessageList.vue'
import StageControl from './chat/StageControl.vue'
import ChatComposer from './chat/ChatComposer.vue'
import ChatProgressPanel from './chat/ChatProgressPanel.vue'
import ChatGeneratingCard from './chat/ChatGeneratingCard.vue'
import PlanPreviewStep from './PlanPreviewStep.vue'
import DispatchResult from './DispatchResult.vue'

const route = useRoute()
const router = useRouter()
const {
  snap,
  loading,
  busy,
  sending,
  mode,
  plan,
  dispatchResult,
  slowPoll,
  elapsed,
  conflictSessions,
  missing,
  composer,
  readonly,
  bootstrap,
  newSession,
  close,
  send,
  retrySend,
  confirm,
  generate,
  refreshStatus,
  setDispatched
} = useChatSession()

const drawer = ref(false)
/** 会话上限弹层：由 conflictSessions（创建会话 409 的返回）驱动，手动关闭即清空 */
const conflictVisible = computed({
  get: () => Array.isArray(conflictSessions.value),
  set: value => {
    if (!value) conflictSessions.value = null
  }
})

const PLACEHOLDER = {
  IDLE: '也可以直接输入，如“考研，华南师范大学学科教学数学”',
  GOAL_TYPE: '也可以直接输入，如“考研，华南师范大学学科教学数学”',
  GOAL_DETAIL: '例如：想考华南师范大学的学科教学（数学），希望一次上岸',
  SUBJECT_INFER: '正在整理科目，请稍候…',
  SUBJECT_CONFIRM: '也可以直接输入要增删的科目',
  DEADLINE: '例如：2027年12月 / 2027-12-20',
  HABIT: '例如：每周 14 小时 / 每天 2 小时',
  ASSESS: '也可以用自己的话描述基础情况',
  MATERIAL: '粘贴教材目录或考纲要点（可跳过）',
  SUMMARY_CONFIRM: '需要改哪一项，也可以直接说'
}

const placeholder = computed(() => snap.view?.placeholder || PLACEHOLDER[snap.stage] || '输入你的回答…')
const maxLength = computed(() => Number(snap.view?.maxLength) || (snap.stage === 'MATERIAL' ? 5000 : 2000))
const example = computed(() => EXAMPLES[snap.stage] || '')

const badgeText = computed(() => {
  if (readonly.value) return UI_TEXT.badgeClosed
  if (mode.value === 'POLLING' || mode.value === 'RETRY' || snap.status === 'GENERATING') return UI_TEXT.badgeGenerating
  if (snap.version > 0) return UI_TEXT.badgeSaved
  return '● 待开始'
})
const badgeClass = computed(() => ({
  warn: mode.value === 'POLLING' || mode.value === 'RETRY' || snap.status === 'GENERATING',
  gray: readonly.value
}))

/* ------------------------------ 动作 ------------------------------ */

const toForm = () => router.push('/study-plan?mode=create')
const toList = () => router.push('/study-plan')

const onDispatched = ({ plan: p, result }) => setDispatched(p, result)

const onNew = async () => {
  try {
    await ElMessageBox.confirm(
      '新建对话会先结束当前这次对话（已收集的内容不会出现在新对话里）。确定继续吗？',
      '新建对话',
      { type: 'warning', confirmButtonText: '新建', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  const ok = await newSession()
  if (ok) ElMessage.success('已开启新对话')
}

const onClose = async () => {
  if (readonly.value) return
  try {
    await ElMessageBox.confirm('结束后本次对话只保留历史记录，可随时在计划列表继续用表单创建。', '结束对话',
      { type: 'info', confirmButtonText: '结束对话', cancelButtonText: '取消' })
  } catch {
    return
  }
  if (await close()) {
    ElMessage.success('本次对话已结束')
    toList()
  }
}

const sidOf = item => item?.sessionId ?? item?.id ?? ''
const stepOf = item => currentStep(item?.stage || 'IDLE')
const statusTextOf = item => ({ OPEN: '收集中', GENERATING: '生成中', CLOSED: '已结束' }[item?.status] || '收集中')

const resume = async item => {
  conflictVisible.value = false
  const sid = sidOf(item)
  if (sid) {
    router.replace({ path: '/plan-chat', query: { sid: String(sid) } })
    await bootstrap(String(sid))
  }
}

// 生成成功且计划已下发/已终态：直接去列表，避免停在只读会话里
watch(mode, value => {
  if (value !== 'TO_LIST') return
  ElMessage.success('该计划已在计划列表中')
  router.push('/study-plan')
})

watch(
  () => route.query.sid,
  sid => {
    if (sid && String(sid) !== String(snap.sessionId)) bootstrap(String(sid))
  }
)

onMounted(() => bootstrap(route.query.sid ? String(route.query.sid) : ''))
</script>

<style scoped>
.chat-page {
  --pc-primary: #438bd5;
  --pc-border: #e8edf2;
  --pc-muted: #8a96a6;
  --pc-muted-weak: #a0a9b5;
  --pc-text: #263445;
  display: flex;
  flex-direction: column;
  min-height: calc(100vh - 120px);
}

.chat-page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 14px;
}
.chat-page-head h1 { font-size: 20px; margin: 0 0 6px; color: #263445; }
.sub { margin: 0; color: var(--pc-muted); font-size: 13px; }

.head-right { display: flex; align-items: center; gap: 8px; flex: none; }
.badge {
  background: #eaf6ef;
  color: #34885b;
  border-radius: 20px;
  padding: 5px 11px;
  font-size: 12px;
  white-space: nowrap;
}
.badge.warn { background: #fdf3e6; color: #b7791f; }
.badge.gray { background: #f1f3f5; color: #788699; }
.mobile-only { display: none; }

.notice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border-radius: 10px;
  padding: 9px 13px;
  font-size: 12px;
  margin-bottom: 12px;
}
.notice.warn { background: #fdf8ee; border: 1px solid #f3e3c8; color: #96702c; }
.notice.muted-bar { background: #f4f6f8; border: 1px solid #e7ebef; color: #788699; }

.chat-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 18px;
  align-items: start;
}

.chat-card {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 216px);
  min-height: 560px;
  background: #fff;
  border: 1px solid var(--pc-border);
  border-radius: 12px;
  box-shadow: 0 4px 16px rgba(39, 56, 74, .03);
  overflow: hidden;
}
.chat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 13px 18px;
  border-bottom: 1px solid #edf0f4;
  font-size: 14px;
  color: #263445;
  flex: none;
}
.head-actions { display: flex; align-items: center; gap: 7px; font-size: 12px; color: #a0a9b5; }
.head-actions a { color: var(--pc-muted); cursor: pointer; }
.head-actions a:hover { color: #438bd5; }
.head-actions i { font-style: normal; color: #cfd6de; }

.chat-side { max-height: calc(100vh - 216px); overflow-y: auto; }

.wide-panel { display: flex; flex-direction: column; }

.mock-done {
  background: #fff;
  border: 1px solid var(--pc-border);
  border-radius: 12px;
  padding: 34px 26px;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
}
.mock-done h4 { margin: 6px 0 0; font-size: 16px; color: #263445; }
.mock-done .muted { margin: 0; max-width: 520px; color: var(--pc-muted); font-size: 13px; line-height: 1.75; }
.mock-done code { background: #f4f6f8; border-radius: 4px; padding: 1px 5px; font-size: 12px; }
.mock-actions { margin-top: 12px; display: flex; gap: 8px; }

.conflict-row {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  border: 1px solid #eef1f4; border-radius: 9px; padding: 9px 12px; margin-bottom: 8px;
}
.cr-main { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.cr-main b { font-size: 13px; color: #33465c; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cr-main small { font-size: 11px; color: #98a2af; }

@media (max-width: 900px) {
  .chat-grid { grid-template-columns: 1fr; }
  .chat-side { display: none; }
  .chat-card { height: calc(100vh - 200px); min-height: 480px; }
  .mobile-only { display: inline-flex; }
  .chat-page-head h1 { font-size: 18px; }
}
</style>
