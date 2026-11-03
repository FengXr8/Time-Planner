<template>
  <div>
    <h3 class="page-title">账号管理</h3>

    <el-card shadow="never">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between">
          <span>已注册账号（{{ list.length }}）</span>
          <div>
            <el-button v-if="canEdit" type="primary" size="small" @click="openCreate">新增账号</el-button>
            <el-button size="small" :loading="loading" @click="load">刷新</el-button>
          </div>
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
        <el-table-column prop="username" label="用户名" width="150" />
        <el-table-column prop="nickname" label="昵称" width="150" />
        <el-table-column label="角色" width="200">
          <template #default="{ row }">
            <el-tag
              v-for="r in row.roles"
              :key="r"
              size="small"
              :type="r === 'ROLE_ADMIN' ? 'danger' : 'info'"
              style="margin-right: 4px"
            >
              {{ roleLabel(r) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="注册时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column v-if="canEdit" label="操作" width="210">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="warning" size="small" @click="openReset(row)">重置密码</el-button>
            <el-button link type="danger" size="small" @click="confirmDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <el-empty v-if="!loading && list.length === 0" description="暂无数据" />
      </el-table>
    </el-card>

    <!-- 新增 / 编辑账号 -->
    <el-dialog v-model="editVisible" :title="editing ? '编辑账号' : '新增账号'" width="480px">
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="80px">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="editForm.username" :disabled="editing" placeholder="4-20 位字母或数字" />
        </el-form-item>
        <el-form-item v-if="!editing" label="密码" prop="password">
          <el-input v-model="editForm.password" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="editForm.nickname" placeholder="选填，默认与用户名相同" />
        </el-form-item>
        <el-form-item label="角色" prop="roleCodes">
          <el-checkbox-group v-model="editForm.roleCodes">
            <el-checkbox v-for="r in roleOptions" :key="r.code" :value="r.code">
              {{ r.name }}
            </el-checkbox>
          </el-checkbox-group>
          <div style="font-size: 12px; color: #909399; line-height: 1.6; margin-top: 4px">
            角色选项来自后端 role 表；「管理员」不会自动包含「普通用户」，两者需分别勾选
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码 -->
    <el-dialog v-model="resetVisible" title="重置密码" width="420px">
      <el-form ref="resetFormRef" :model="resetForm" :rules="resetRules" label-width="80px">
        <el-form-item label="账号">
          <span>{{ resetForm.username }}</span>
        </el-form-item>
        <el-form-item label="新密码" prop="password">
          <el-input v-model="resetForm.password" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitReset">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { me } from '../api/auth'
import { useUserStore } from '../stores/user'
import { createAccount, deleteAccount, listRoles, listUsers, resetAccountPassword, updateAccount } from '../api/admin'

const store = useUserStore()
const canEdit = computed(() => store.hasPermission('user:edit'))

const list = ref([])
const loading = ref(false)
const forbidden = ref(false)

// 角色选项取自后端 role 表，避免前端硬编码角色组合
const roleOptions = ref([])

const editVisible = ref(false)
const editing = ref(false)
const saving = ref(false)
const editFormRef = ref()
const editForm = reactive({ id: null, username: '', password: '', nickname: '', roleCodes: [] })
const editRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 50, message: '长度 3-50 位', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 50, message: '密码至少 6 位', trigger: 'blur' }
  ],
  roleCodes: [{ required: true, message: '至少选择一个角色', trigger: 'change' }]
}

const resetVisible = ref(false)
const resetFormRef = ref()
const resetForm = reactive({ id: null, username: '', password: '' })
const resetRules = {
  password: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 50, message: '密码至少 6 位', trigger: 'blur' }
  ]
}

function formatTime(v) {
  if (!v) return '-'
  return String(v).replace('T', ' ').substring(0, 19)
}

// 角色名称以 role 表为准，加载失败时退回显示角色代码
function roleLabel(code) {
  const hit = roleOptions.value.find(r => r.code === code)
  return hit ? hit.name : code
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

async function loadRoles() {
  try {
    roleOptions.value = await listRoles()
  } catch {
    roleOptions.value = []
  }
}

function openCreate() {
  editing.value = false
  Object.assign(editForm, { id: null, username: '', password: '', nickname: '', roleCodes: ['ROLE_USER'] })
  editVisible.value = true
  nextTick(() => editFormRef.value?.clearValidate())
}

function openEdit(row) {
  editing.value = true
  // 只保留后端仍存在的角色，防止历史脏数据回显成无效勾选项
  const validCodes = new Set(roleOptions.value.map(r => r.code))
  Object.assign(editForm, {
    id: row.id,
    username: row.username,
    password: '',
    nickname: row.nickname || '',
    roleCodes: (row.roles || []).filter(code => validCodes.has(code))
  })
  editVisible.value = true
  nextTick(() => editFormRef.value?.clearValidate())
}

async function submitEdit() {
  await editFormRef.value.validate(async valid => {
    if (!valid) return
    saving.value = true
    try {
      if (editing.value) {
        await updateAccount(editForm.id, { nickname: editForm.nickname, roleCodes: [...editForm.roleCodes] })
        ElMessage.success('账号已保存')
      } else {
        await createAccount({
          username: editForm.username,
          password: editForm.password,
          nickname: editForm.nickname,
          roleCodes: [...editForm.roleCodes]
        })
        ElMessage.success('账号已创建')
      }
      editVisible.value = false
      await load()
    } catch {
      // 错误提示由 request 拦截器统一弹出
    } finally {
      saving.value = false
    }
  })
}

function openReset(row) {
  Object.assign(resetForm, { id: row.id, username: row.username, password: '' })
  resetVisible.value = true
  nextTick(() => resetFormRef.value?.clearValidate())
}

async function confirmDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除账号「${row.username}」吗？删除后该账号将无法登录，此操作不可恢复。`,
      '删除账号',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    // 用户取消
    return
  }
  try {
    await deleteAccount(row.id)
    ElMessage.success('账号已删除')
    await load()
  } catch {
    // 错误提示由 request 拦截器统一弹出
  }
}

async function submitReset() {
  await resetFormRef.value.validate(async valid => {
    if (!valid) return
    saving.value = true
    try {
      await resetAccountPassword(resetForm.id, { password: resetForm.password })
      ElMessage.success('密码已重置')
      resetVisible.value = false
    } catch {
      // 错误提示由 request 拦截器统一弹出
    } finally {
      saving.value = false
    }
  })
}

onMounted(async () => {
  // 老 token 的权限快照可能不含 user:edit，进入页面时补全一次
  try {
    store.setAuth(await me())
  } catch {
    // 认证失效由 request 拦截器处理
  }
  await Promise.all([loadRoles(), load()])
})
</script>
