<template>
  <div>
    <h3 class="page-title">首页</h3>

    <el-row :gutter="16">
      <el-col :span="6">
        <el-card shadow="never">
          <template #header>后端服务状态</template>
          <el-tag :type="backendOk ? 'success' : 'danger'">{{ backendOk ? '在线' : '离线' }}</el-tag>
          <p style="margin: 12px 0 0; font-size: 13px; color: #909399">
            {{ backendMsg }}
          </p>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never">
          <template #header>当前用户</template>
          <div style="font-size: 18px; font-weight: 600">{{ store.nickname || '-' }}</div>
          <p style="margin: 12px 0 0; font-size: 13px; color: #909399">用户 ID：{{ store.userId || '-' }}</p>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never">
          <template #header>今日</template>
          <div style="font-size: 18px; font-weight: 600">{{ today }}</div>
          <p style="margin: 12px 0 0; font-size: 13px; color: #909399">记录 → 规划 → 执行 → 调整</p>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never">
          <template #header>今日记录</template>
          <div style="font-size: 18px; font-weight: 600">{{ todayRecorded }}</div>
          <p style="margin: 12px 0 0; font-size: 13px; color: #909399">未记录 {{ todayUnrecorded }}</p>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" style="margin-top: 16px">
      <template #header>模块开发进度</template>
      <el-table :data="modules" style="width: 100%">
        <el-table-column prop="code" label="模块" width="70" />
        <el-table-column prop="name" label="名称" width="160" />
        <el-table-column prop="desc" label="说明" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.done ? 'success' : 'info'" size="small">
              {{ row.done ? '已打通' : '待开发' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ping } from '../api/auth'
import { getSummary } from '../api/timeBlock'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const backendOk = ref(false)
const backendMsg = ref('检测中...')
const todayRecorded = ref('-')
const todayUnrecorded = ref('-')

const pad = n => String(n).padStart(2, '0')
const todayIso = (() => {
  const d = new Date()
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
})()
const fmtMinutes = m => (m >= 60 ? `${Math.floor(m / 60)} 小时 ${m % 60} 分` : `${m || 0} 分钟`)
const today = new Date().toLocaleDateString('zh-CN', {
  year: 'numeric',
  month: 'long',
  day: 'numeric',
  weekday: 'long'
})

const modules = [
  { code: 'A', name: '用户与认证', desc: '注册、登录、JWT 鉴权、用户画像', done: true },
  { code: 'B', name: '时间记录', desc: '时间块 CRUD、24h 时间轴、重叠校验、快速补录', done: false },
  { code: 'C', name: '每日清单与打卡', desc: '00:30 定时生成清单、状态机、连续打卡天数', done: false },
  { code: 'D', name: '学习计划管理', desc: '目标四元组录入、LLM 生成计划、预览确认、模板兜底', done: false },
  { code: 'E', name: '计划拆分与调度', desc: '阶段→周→日三级拆解、幂等下发、滚动重规划', done: false },
  { code: 'F', name: '统计分析', desc: '学习投入时长、完成率、计划 vs 实际', done: false },
  { code: 'G', name: '系统支撑', desc: '定时任务、提示词模板管理、LLM 调用日志、CSV 导出', done: false }
]

onMounted(async () => {
  const start = Date.now()
  try {
    const msg = await ping()
    backendOk.value = true
    backendMsg.value = `${msg}（耗时 ${Date.now() - start}ms）`
  } catch (e) {
    backendOk.value = false
    backendMsg.value = `无法连接后端：${e.message}。请在 time-planner 目录执行 .\\run.ps1`
  }

  try {
    const s = await getSummary(todayIso)
    todayRecorded.value = fmtMinutes(s.totalMinutes)
    todayUnrecorded.value = fmtMinutes(s.unrecordedMinutes)
  } catch {
    todayRecorded.value = '暂无数据'
    todayUnrecorded.value = '-'
  }
})
</script>
