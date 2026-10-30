<template>
  <div>
    <h3 class="page-title">账号管理</h3>

    <el-card shadow="never">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between">
          <span>已注册账号（{{ list.length }}）</span>
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
        </div>
      </template>

      <el-alert
        v-if="forbidden"
        title="当前账号没有查看账号列表的权限（需要 user:list）"
        type="warning"
        show-icon
        :closable="false"
        style="margin-bottom: 16px"
      />

      <el-table v-loading="loading" :data="list" style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="username" label="用户名" width="160" />
        <el-table-column prop="nickname" label="昵称" width="160" />
        <el-table-column label="角色" width="200">
          <template #default="{ row }">
            <el-tag v-for="r in row.roles" :key="r" size="small" :type="r === 'ROLE_ADMIN' ? 'danger' : 'info'" style="margin-right: 4px">
              {{ r === 'ROLE_ADMIN' ? '管理员' : '普通用户' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="注册时间">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-empty v-if="!loading && list.length === 0" description="暂无数据" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { listUsers } from '../api/admin'

const list = ref([])
const loading = ref(false)
const forbidden = ref(false)

function formatTime(v) {
  if (!v) return '-'
  return String(v).replace('T', ' ').substring(0, 19)
}

async function load() {
  loading.value = true
  forbidden.value = false
  try {
    list.value = await listUsers()
  } catch (e) {
    if (e?.response?.status === 403) {
      forbidden.value = true
    }
    list.value = []
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
