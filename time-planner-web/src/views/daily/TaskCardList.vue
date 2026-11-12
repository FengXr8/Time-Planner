<template>
  <div v-loading="loading" class="task-card-list">
    <template v-if="tasks.length">
      <div v-if="planTasks.length" class="group">
        <div class="group-title">计划任务 <span class="group-count">{{ planTasks.length }}</span></div>
        <div v-for="t in planTasks" :key="t.id" class="task-card" :class="cardClass(t)">
          <div class="bar" />
          <button
            type="button"
            class="check"
            :class="{ checked: t.status === 'DONE' }"
            :disabled="t.status === 'SKIPPED'"
            @click="$emit('toggle', t, t.status !== 'DONE')"
          >
            <el-icon v-if="t.status === 'DONE'"><Check /></el-icon>
          </button>
          <div class="body">
            <div class="title-row">
              <span class="title">{{ t.title }}</span>
              <el-tag v-if="t.status === 'SKIPPED'" type="info" size="small">已跳过</el-tag>
            </div>
            <div class="subtitle">
              {{ t.planTitle || '学习计划' }}<template v-if="t.phaseName"> · {{ t.phaseName }}</template>
            </div>
          </div>
          <div class="meta">
            <span class="mins">{{ t.estMinutes ? t.estMinutes + ' 分钟' : '—' }}</span>
            <span class="prio" :class="'p' + t.priority">{{ priorityText(t.priority) }}</span>
          </div>
          <el-dropdown trigger="click" @command="cmd => onCommand(cmd, t)">
            <el-button class="more" text circle>
              <el-icon><MoreFilled /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="t.status === 'SKIPPED'" command="restore">取消跳过</el-dropdown-item>
                <el-dropdown-item v-else-if="t.status === 'DONE'" command="record">
                  {{ hasRecord(t) ? '编辑补记' : '补记时间' }}
                </el-dropdown-item>
                <template v-else-if="t.status === 'TODO'">
                  <el-dropdown-item command="skip">跳过</el-dropdown-item>
                  <el-dropdown-item command="defer">顺延到…</el-dropdown-item>
                  <el-dropdown-item v-if="t.source === 'MANUAL'" command="split">拆分</el-dropdown-item>
                  <el-dropdown-item command="shorten">缩短时长</el-dropdown-item>
                </template>
                <template v-if="t.source === 'MANUAL'">
                  <el-dropdown-item command="edit">编辑</el-dropdown-item>
                  <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                </template>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>

      <div v-if="manualTasks.length" class="group">
        <div class="group-title">手工任务 <span class="group-count">{{ manualTasks.length }}</span></div>
        <div v-for="t in manualTasks" :key="t.id" class="task-card" :class="cardClass(t)">
          <div class="bar" />
          <button
            type="button"
            class="check"
            :class="{ checked: t.status === 'DONE' }"
            :disabled="t.status === 'SKIPPED'"
            @click="$emit('toggle', t, t.status !== 'DONE')"
          >
            <el-icon v-if="t.status === 'DONE'"><Check /></el-icon>
          </button>
          <div class="body">
            <div class="title-row">
              <span class="title">{{ t.title }}</span>
              <el-tag v-if="t.status === 'SKIPPED'" type="info" size="small">已跳过</el-tag>
            </div>
          </div>
          <div class="meta">
            <span class="mins">{{ t.estMinutes ? t.estMinutes + ' 分钟' : '—' }}</span>
            <span class="prio" :class="'p' + t.priority">{{ priorityText(t.priority) }}</span>
          </div>
          <el-dropdown trigger="click" @command="cmd => onCommand(cmd, t)">
            <el-button class="more" text circle>
              <el-icon><MoreFilled /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="t.status === 'SKIPPED'" command="restore">取消跳过</el-dropdown-item>
                <el-dropdown-item v-else-if="t.status === 'DONE'" command="record">
                  {{ hasRecord(t) ? '编辑补记' : '补记时间' }}
                </el-dropdown-item>
                <template v-else-if="t.status === 'TODO'">
                  <el-dropdown-item command="skip">跳过</el-dropdown-item>
                  <el-dropdown-item command="defer">顺延到…</el-dropdown-item>
                  <el-dropdown-item v-if="t.source === 'MANUAL'" command="split">拆分</el-dropdown-item>
                  <el-dropdown-item command="shorten">缩短时长</el-dropdown-item>
                </template>
                <template v-if="t.source === 'MANUAL'">
                  <el-dropdown-item command="edit">编辑</el-dropdown-item>
                  <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                </template>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
    </template>

    <div v-else class="empty">
      <el-icon :size="36" color="#c0c4cc"><Calendar /></el-icon>
      <p>这一天还没有任务</p>
      <p class="empty-sub">点右上角「新增任务」开始</p>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  loading: Boolean,
  /** 已补记时间块映射：taskId -> block */
  recordedBlocks: { type: Object, default: () => ({}) }
})

const emit = defineEmits(['toggle', 'skip', 'restore', 'record', 'edit', 'delete', 'defer', 'split', 'shorten'])

const PRIORITY_TEXT = { 1: '核心', 2: '重要', 3: '可选' }

const planTasks = computed(() => props.tasks.filter(t => t.source === 'PLAN'))
const manualTasks = computed(() => props.tasks.filter(t => t.source !== 'PLAN'))

const priorityText = p => PRIORITY_TEXT[p] || '—'
const hasRecord = t => !!props.recordedBlocks[t.id]

function cardClass(t) {
  return {
    done: t.status === 'DONE',
    skipped: t.status === 'SKIPPED',
    ['p' + (t.priority || 3)]: true
  }
}

function onCommand(cmd, task) {
  emit(cmd, task)
}
</script>

<style scoped>
.task-card-list {
  min-height: 120px;
}
.group {
  margin-bottom: 16px;
}
.group-title {
  font-size: 14px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 10px;
}
.group-count {
  font-size: 12px;
  font-weight: normal;
  color: #909399;
  margin-left: 4px;
}
.task-card {
  display: flex;
  align-items: center;
  gap: 12px;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 12px 14px 12px 0;
  margin-bottom: 10px;
  position: relative;
  overflow: hidden;
  transition: opacity 0.2s;
}
.task-card:hover {
  border-color: #d9ecff;
}
.task-card.done {
  opacity: 0.55;
}
.task-card.done .title {
  text-decoration: line-through;
  color: #909399;
}
.task-card.skipped {
  opacity: 0.6;
}
.bar {
  width: 4px;
  align-self: stretch;
  flex-shrink: 0;
}
.task-card.p1 .bar {
  background: #f56c6c;
}
.task-card.p2 .bar {
  background: #e6a23c;
}
.task-card.p3 .bar {
  background: #c0c4cc;
}
.task-card.done .bar,
.task-card.skipped .bar {
  background: #dcdfe6;
}
.check {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  border: 2px solid #c0c4cc;
  background: #fff;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  flex-shrink: 0;
  transition: all 0.15s;
}
.check:hover {
  border-color: #67c23a;
}
.check.checked {
  border-color: #67c23a;
  background: #67c23a;
  color: #fff;
}
.check:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}
.body {
  flex: 1;
  min-width: 0;
}
.title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.title {
  font-size: 14px;
  color: #303133;
  font-weight: 500;
}
.subtitle {
  font-size: 12px;
  color: #909399;
  margin-top: 4px;
}
.meta {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}
.mins {
  font-size: 13px;
  color: #606266;
  min-width: 56px;
  text-align: right;
}
.prio {
  font-size: 12px;
}
.prio.p1 {
  color: #f56c6c;
}
.prio.p2 {
  color: #e6a23c;
}
.prio.p3 {
  color: #909399;
}
.more {
  flex-shrink: 0;
  color: #909399;
}
.empty {
  background: #fff;
  border: 1px dashed #dcdfe6;
  border-radius: 8px;
  padding: 48px 0;
  text-align: center;
}
.empty p {
  margin: 10px 0 0;
  color: #606266;
  font-size: 14px;
}
.empty .empty-sub {
  font-size: 12px;
  color: #909399;
}
</style>
