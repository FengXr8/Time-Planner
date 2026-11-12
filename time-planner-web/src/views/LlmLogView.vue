<template>
  <div>
    <h3 class="page-title">LLM 调用日志</h3>

    <el-card shadow="never">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between">
          <span>调用记录（最近 {{ total }} 条）</span>
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
        </div>
      </template>

      <!-- 筛选条 -->
      <el-form :inline="true" :model="filters" style="margin-bottom: 16px">
        <el-form-item label="场景">
          <el-select v-model="filters.scene" placeholder="全部" clearable style="width: 130px">
            <el-option label="EXAM" value="EXAM" />
            <el-option label="SKILL" value="SKILL" />
            <el-option label="REPLAN" value="REPLAN" />
          </el-select>
        </el-form-item>
        <el-form-item label="解析结果">
          <el-select v-model="filters.parseSuccess" placeholder="全部" clearable style="width: 110px">
            <el-option label="成功" :value="1" />
            <el-option label="失败" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item label="最终来源">
          <el-select v-model="filters.finalSource" placeholder="全部" clearable style="width: 150px">
            <el-option label="LLM" value="LLM" />
            <el-option label="RULE_FALLBACK" value="RULE_FALLBACK" />
            <el-option label="RULE" value="RULE" />
            <el-option label="LLM_RETRY" value="LLM_RETRY" />
          </el-select>
        </el-form-item>
        <el-form-item label="计划ID">
          <el-input v-model="filters.planId" placeholder="选填" clearable style="width: 110px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" size="small" @click="reload">查询</el-button>
          <el-button size="small" @click="resetFilters">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="records" style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="scene" label="场景" width="80" />
        <el-table-column prop="planId" label="计划" width="80" />
        <el-table-column label="解析" width="70">
          <template #default="{ row }">
            <el-tag v-if="row.parseSuccess === 1" size="small" type="success">成功</el-tag>
            <el-tag v-else size="small" type="danger">失败</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="finalSource" label="来源" width="130">
          <template #default="{ row }">
            <el-tag :type="sourceTagType(row.finalSource)" size="small">{{ row.finalSource }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="retryCount" label="重试" width="60" />
        <el-table-column prop="latencyMs" label="延迟(ms)" width="90" />
        <el-table-column label="Token" width="130">
          <template #default="{ row }">
            <span>{{ row.promptTokens || 0 }} + {{ row.completionTokens || 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="错误信息" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.errorMsg" style="color: #f56c6c; font-size: 12px">{{ row.errorMsg }}</span>
            <span v-else style="color: #c0c4cc">—</span>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="170">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
        <el-empty v-if="!loading && records.length === 0" description="暂无日志" />
      </el-table>

      <div style="margin-top: 16px; text-align: right">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @current-change="load"
          @size-change="reload"
        />
      </div>
    </el-card>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="调用详情" size="60%">
      <div v-if="detail">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="场景">{{ detail.scene }}</el-descriptions-item>
          <el-descriptions-item label="计划ID">{{ detail.planId || '—' }}</el-descriptions-item>
          <el-descriptions-item label="模板ID">{{ detail.templateId || '—' }}</el-descriptions-item>
          <el-descriptions-item label="解析结果">
            <el-tag v-if="detail.parseSuccess === 1" type="success">成功</el-tag>
            <el-tag v-else type="danger">失败</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="最终来源">
            <el-tag :type="sourceTagType(detail.finalSource)">{{ detail.finalSource }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="重试次数">{{ detail.retryCount }}</el-descriptions-item>
          <el-descriptions-item label="延迟">{{ detail.latencyMs || 0 }} ms</el-descriptions-item>
          <el-descriptions-item label="Prompt Token">{{ detail.promptTokens || 0 }}</el-descriptions-item>
          <el-descriptions-item label="Completion Token">{{ detail.completionTokens || 0 }}</el-descriptions-item>
          <el-descriptions-item label="调用时间" :span="2">{{ formatTime(detail.createdAt) }}</el-descriptions-item>
        </el-descriptions>

        <h4 style="margin-top: 20px">错误信息</h4>
        <el-input v-model="detail.errorMsg" type="textarea" :rows="3" readonly placeholder="无" />

        <h4 style="margin-top: 16px">原始响应（rawResponse）</h4>
        <el-input v-model="detail.rawResponse" type="textarea" :rows="12" readonly placeholder="无" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { pageLlmLogs, getLlmLog } from '../api/llmLog'

const loading = ref(false)
const records = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

const filters = reactive({ scene: '', parseSuccess: null, finalSource: '', planId: '' })

const sourceTagType = s => {
  if (s === 'LLM') return 'success'
  if (s === 'RULE_FALLBACK') return 'danger'
  if (s === 'LLM_RETRY') return 'warning'
  return 'info'
}

const formatTime = t => {
  if (!t) return ''
  const d = typeof t === 'string' ? new Date(t) : t
  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

const buildParams = () => {
  const p = { page: page.value, size: size.value }
  if (filters.scene) p.scene = filters.scene
  if (filters.parseSuccess !== null && filters.parseSuccess !== '') p.parseSuccess = filters.parseSuccess
  if (filters.finalSource) p.finalSource = filters.finalSource
  if (filters.planId) p.planId = Number(filters.planId)
  return p
}

const load = async () => {
  loading.value = true
  try {
    const res = await pageLlmLogs(buildParams())
    records.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

const reload = () => {
  page.value = 1
  load()
}

const resetFilters = () => {
  filters.scene = ''
  filters.parseSuccess = null
  filters.finalSource = ''
  filters.planId = ''
  reload()
}

// ---------- 详情 ----------
const detailVisible = ref(false)
const detail = ref(null)

const openDetail = async row => {
  detail.value = row
  detailVisible.value = true
  // 拉取完整详情（含 rawResponse）
  try {
    detail.value = await getLlmLog(row.id)
  } catch (e) {
    // 列表数据已含大部分字段，拉取失败不影响展示
  }
}

onMounted(load)
</script>
