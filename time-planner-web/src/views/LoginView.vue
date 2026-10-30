<template>
  <div class="login-page">
    <div class="login-card">
      <h2 class="login-title">时间管理与任务规划系统</h2>
      <p class="login-subtitle">记录 · 规划 · 执行 · 调整</p>

      <el-alert
        v-if="backendDown"
        :title="`后端服务未连接（${backendError}）`"
        type="error"
        description="请先在 time-planner 目录执行 .\\run.ps1 启动后端，再刷新本页。"
        show-icon
        :closable="false"
        style="margin-bottom: 16px"
      />

      <el-tabs v-model="activeTab" stretch>
        <el-tab-pane label="登录" name="login">
          <el-form ref="loginFormRef" :model="loginForm" :rules="loginRules" label-position="top">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="loginForm.username" placeholder="请输入用户名" @keyup.enter="submitLogin" />
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input
                v-model="loginForm.password"
                type="password"
                show-password
                placeholder="请输入密码"
                @keyup.enter="submitLogin"
              />
            </el-form-item>
            <el-button type="primary" style="width: 100%" :loading="loading" @click="submitLogin">登录</el-button>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="注册" name="register">
          <el-form ref="regFormRef" :model="regForm" :rules="regRules" label-position="top">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="regForm.username" placeholder="4-20 位字母或数字" />
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input v-model="regForm.password" type="password" show-password placeholder="至少 6 位" />
            </el-form-item>
            <el-form-item label="昵称" prop="nickname">
              <el-input v-model="regForm.nickname" placeholder="选填，默认与用户名相同" />
            </el-form-item>
            <el-button type="primary" style="width: 100%" :loading="loading" @click="submitRegister">注册并登录</el-button>
          </el-form>
        </el-tab-pane>
      </el-tabs>

      <p class="login-footer">后端接口：/api/auth/login、/api/auth/register</p>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { login, ping, register } from '../api/auth'
import { useUserStore } from '../stores/user'

const router = useRouter()
const store = useUserStore()

const activeTab = ref('login')
const loading = ref(false)
const backendDown = ref(false)
const backendError = ref('')

const loginFormRef = ref()
const regFormRef = ref()

const loginForm = reactive({ username: '', password: '' })
const regForm = reactive({ username: '', password: '', nickname: '' })

const loginRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}
const regRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 4, max: 20, message: '长度 4-20 位', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' }
  ]
}

onMounted(async () => {
  try {
    await ping()
    backendDown.value = false
  } catch (e) {
    backendDown.value = true
    backendError.value = e.message || '未知错误'
  }
})

async function submitLogin() {
  await loginFormRef.value.validate(async valid => {
    if (!valid) return
    loading.value = true
    try {
      const data = await login(loginForm)
      store.setAuth(data)
      ElMessage.success(`欢迎回来，${data.nickname}`)
      router.push('/dashboard')
    } finally {
      loading.value = false
    }
  })
}

async function submitRegister() {
  await regFormRef.value.validate(async valid => {
    if (!valid) return
    loading.value = true
    try {
      await register({ username: regForm.username, password: regForm.password, nickname: regForm.nickname })
      ElMessage.success('注册成功，正在自动登录')
      const data = await login({ username: regForm.username, password: regForm.password })
      store.setAuth(data)
      router.push('/dashboard')
    } finally {
      loading.value = false
    }
  })
}
</script>
