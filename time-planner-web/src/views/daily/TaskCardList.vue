<template>
  <div v-loading="loading" class="task-list">
    <template v-if="tasks.length">
      <div
        v-for="t in tasks"
        :key="t.id"
        class="task-card"
        :class="{ done: t.status === 'DONE', skipped: t.status === 'SKIPPED' }"
      >
        <!-- 勾选框：方形圆角 6px -->
        <button
          type="button"
          class="check"
          :class="checkClass(t)"
          :disabled="!canEdit || t.status === 'SKIPPED'"
          :aria-label="t.status === 'DONE' ? '标记为未完成' : '标记为完成'"
          @click="$emit('toggle', t, t.status !== 'DONE')"
        >
          <SgIcon v-if="t.status === 'DONE'" name="check" :size="14" :stroke-width="2.6" />
          <span v-else-if="t.status === 'SKIPPED'" class="dash" />
        </button>

        <!-- 中间：标题 + 标签 -->
        <div class="body">
          <div class="title">{{ t.title }}</div>
          <div class="tags">
            <span class="prio" :class="'p' + (t.priority || 3)">{{ prioText(t.priority) }}</span>
            <span v-if="t.source === 'PLAN' && t.planTitle" class="plan-src">
              {{ t.planTitle }}<template v-if="t.phaseName"> · {{ t.phaseName }}</template>
            </span>
            <span v-if="t.status === 'SKIPPED'" class="skip-tag">已跳过</span>
          </div>
        </div>

        <!-- 右侧：目标分钟 + 铅笔 + 三个点（仅手工任务） -->
        <div class="right">
          <span class="mins">目标 {{ t.estMinutes || 0 }} 分钟</span>
          <template v-if="canEdit && t.source === 'MANUAL'">
            <button type="button" class="icon-btn" title="编辑" @click="$emit('edit', t)">
              <SgIcon name="edit" :size="17" />
            </button>
            <el-dropdown trigger="click" popper-class="sg-dropdown" @command="cmd => onCommand(cmd, t)">
              <button type="button" class="icon-btn" title="更多">
                <SgIcon name="more" :size="18" />
              </button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="t.status === 'SKIPPED'" command="restore">取消跳过</el-dropdown-item>
                  <el-dropdown-item v-else-if="t.status === 'DONE'" command="record">
                    {{ hasRecord(t) ? '编辑补记' : '补记时间' }}
                  </el-dropdown-item>
                  <template v-else>
                    <el-dropdown-item command="skip">跳过</el-dropdown-item>
                    <el-dropdown-item command="defer">顺延到…</el-dropdown-item>
                    <el-dropdown-item command="shorten">缩短时长</el-dropdown-item>
                    <el-dropdown-item command="split">拆分</el-dropdown-item>
                  </template>
                  <el-dropdown-item command="edit" divided>编辑</el-dropdown-item>
                  <el-dropdown-item command="delete">删除</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </div>
      </div>
    </template>

    <div v-else class="sg-card card empty">
      <div class="sg-empty">
        <SgIcon name="list" :size="40" :stroke-width="1.3" />
        <span>{{ emptyText }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import SgIcon from '../../components/sg/SgIcon.vue'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  loading: Boolean,
  recordedBlocks: { type: Object, default: () => ({}) },
  canEdit: { type: Boolean, default: true },
  searchQ: { type: String, default: '' }
})

const emit = defineEmits([
  'toggle',
  'skip',
  'restore',
  'record',
  'edit',
  'delete',
  'defer',
  'split',
  'shorten'
])

const PRIORITY_TEXT = { 1: '核心', 2: '重要', 3: '可选' }
const prioText = p => PRIORITY_TEXT[p] || '可选'
const hasRecord = t => !!props.recordedBlocks[t.id]

const checkClass = t => ({
  done: t.status === 'DONE',
  skipped: t.status === 'SKIPPED'
})

const emptyText = computed(() =>
  props.searchQ
    ? `没有找到匹配「${props.searchQ}」的任务`
    : '这一天还没有任务，点上方「添加今日任务」开始'
)

function onCommand(cmd, task) {
  emit(cmd, task)
}
</script>

<style scoped>
.task-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 120px;
}

.task-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  background: rgba(255, 251, 244, 0.86);
  border: 1.5px solid var(--sg-line);
  border-radius: var(--sg-radius);
  box-shadow: 0 3px 12px rgba(120, 90, 60, 0.06);
  transition: border-color 0.15s ease, box-shadow 0.15s ease, transform 0.15s ease;
}
.task-card:hover {
  border-color: rgba(243, 167, 163, 0.45);
  box-shadow: 0 6px 18px rgba(120, 90, 60, 0.1);
  transform: translateY(-1px);
}
.task-card.done {
  opacity: 0.85;
}
.task-card.done .title {
  opacity: 0.6;
}
.task-card.skipped {
  opacity: 0.7;
}

/* 勾选框 */
.check {
  flex-shrink: 0;
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  padding: 0;
  border: 1.6px solid rgba(91, 70, 54, 0.3);
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.7);
  color: transparent;
  cursor: pointer;
  transition: all 0.15s ease;
}
.check:hover:not(:disabled) {
  border-color: var(--sg-mint-deep);
}
.check.done {
  border-color: var(--sg-mint-deep);
  background: var(--sg-mint-deep);
  color: #fff;
}
.check.skipped {
  border-color: #cdbfae;
  background: #cdbfae;
  cursor: not-allowed;
}
.check:disabled {
  cursor: not-allowed;
}
.check .dash {
  width: 10px;
  height: 2px;
  border-radius: 2px;
  background: #fff;
}

/* 中间内容 */
.body {
  flex: 1;
  min-width: 0;
}
.title {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--sg-brown);
  line-height: 1.4;
  word-break: break-word;
}
.tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 5px;
}
.prio {
  display: inline-block;
  padding: 1px 10px;
  border-radius: 999px;
  font-family: var(--sg-font-round);
  font-size: 11.5px;
  font-weight: 700;
  line-height: 1.7;
}
.prio.p1 {
  background: rgba(243, 167, 163, 0.28);
  color: var(--sg-coral-deep);
}
.prio.p2 {
  background: rgba(246, 201, 140, 0.32);
  color: var(--sg-tangerine-deep);
}
.prio.p3 {
  background: rgba(169, 207, 232, 0.3);
  color: var(--sg-sky-deep);
}
.plan-src {
  font-size: 11.5px;
  color: var(--sg-brown-3);
}
.skip-tag {
  padding: 1px 10px;
  border-radius: 999px;
  background: rgba(163, 146, 127, 0.2);
  font-size: 11.5px;
  font-weight: 700;
  color: var(--sg-brown-3);
}

/* 右侧 */
.right {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 6px;
}
.mins {
  margin-right: 4px;
  font-size: 12.5px;
  color: var(--sg-brown-2);
}
.icon-btn {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: var(--sg-brown-3);
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}
.icon-btn:hover {
  background: rgba(243, 167, 163, 0.2);
  color: var(--sg-coral-deep);
}

/* 空态 */
.empty {
  padding: 8px;
}
.empty .sg-empty {
  padding: 40px 12px;
}
</style>
