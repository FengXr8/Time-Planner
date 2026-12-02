<template>
  <div class="sg-page">
    <!-- 飘落樱花瓣与星光粒子（纯装饰，pointer-events 关闭） -->
    <div class="sg-petals" aria-hidden="true">
      <span
        v-for="(p, i) in petals"
        :key="'petal-' + i"
        class="petal"
        :style="{ left: p.left, width: p.size, height: p.size, background: p.color, animationDuration: p.dur, animationDelay: p.delay }"
      />
      <span
        v-for="(s, i) in sparks"
        :key="'spark-' + i"
        class="spark"
        :style="{ left: s.left, top: s.top, animationDelay: s.delay }"
      />
    </div>

    <main class="sg-wrap">
      <!-- 品牌区：手绘书本与嫩芽 + 小猫点缀 -->
      <header class="sg-brand">
        <div class="sg-logo-row">
          <svg class="sg-logo" viewBox="0 0 64 64" role="img" aria-label="拾光笔记徽标">
            <path d="M32 26 V13" stroke="#7FA85E" stroke-width="2.6" fill="none" stroke-linecap="round" />
            <path d="M32 18 C27 16 24 11 26 7 C31 8 33 12 32 18 Z" fill="#A9C98A" />
            <path d="M32 15 C36 13 40 10 39 6 C34 7 31 10 32 15 Z" fill="#8FB56C" />
            <path d="M9 36 C18 30 28 30 32 34 C36 30 46 30 55 36 L55 49 C46 43 36 43 32 47 C28 43 18 43 9 49 Z" fill="#FFF9EE" stroke="#C9A87C" stroke-width="2.2" stroke-linejoin="round" />
            <path d="M32 34 V47" stroke="#C9A87C" stroke-width="2.2" fill="none" />
          </svg>
          <svg class="sg-cat" viewBox="0 0 44 38" role="img" aria-label="小猫">
            <path d="M9 15 L6 4 L16 10 Z" fill="#F5C4B3" />
            <path d="M35 15 L38 4 L28 10 Z" fill="#F5C4B3" />
            <ellipse cx="22" cy="22" rx="14" ry="11.5" fill="#FFF6E8" stroke="#D8B08C" stroke-width="1.8" />
            <circle cx="17" cy="20" r="1.7" fill="#6B5442" />
            <circle cx="27" cy="20" r="1.7" fill="#6B5442" />
            <path d="M20 25 Q22 27 24 25" stroke="#C98A76" stroke-width="1.6" fill="none" stroke-linecap="round" />
            <path d="M6 22 L12 23 M6 26 L12 25 M38 22 L32 23 M38 26 L32 25" stroke="#D8B08C" stroke-width="1.2" stroke-linecap="round" />
          </svg>
        </div>
        <h1 class="sg-title">Time Planner</h1>
        <p class="sg-subtitle">个人时间规划 · 学习计划 </p>
      </header>

      <!-- 单卡片 + Tab 切换（图1 原型口径） -->
      <section class="sg-card">
        <div class="sg-tabs" role="tablist">
          <button type="button" class="sg-tab" :class="{ active: mode === 'login' }" role="tab" @click="switchMode('login')">登录</button>
          <button type="button" class="sg-tab" :class="{ active: mode === 'register' }" role="tab" @click="switchMode('register')">注册</button>
        </div>

        <el-alert
          v-if="backendDown"
          :title="`后端服务未连接（${backendError}）`"
          type="error"
          description="请先在 time-planner 目录执行 .\\run.ps1 启动后端，再刷新本页。"
          show-icon
          :closable="false"
          class="sg-alert"
        />

        <!-- 登录 -->
        <el-form v-show="mode === 'login'" ref="loginFormRef" :model="loginForm" :rules="loginRules" label-position="top" class="sg-form" @submit.prevent>
          <el-form-item label="账号" prop="account">
            <el-input v-model="loginForm.account" placeholder="请输入用户名或邮箱" :prefix-icon="false" @keyup.enter="submitLogin">
              <template #prefix>
                <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
                  <rect x="2" y="4" width="16" height="12" rx="3" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M3 6.2 L10 12 L17 6.2" fill="none" stroke="#B99B7C" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
              </template>
            </el-input>
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="loginForm.password" type="password" show-password placeholder="请输入密码" @keyup.enter="submitLogin">
              <template #prefix>
                <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
                  <rect x="4" y="9" width="12" height="8" rx="3" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M7 9 V7 a3 3 0 0 1 6 0 v2" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                </svg>
              </template>
            </el-input>
          </el-form-item>
          <div class="sg-row">
            <el-checkbox v-model="remember" class="sg-remember">记住我</el-checkbox>
            <a class="sg-link" @click.prevent="onForgot">忘记密码？</a>
          </div>
          <el-button type="primary" class="sg-btn sg-btn-login" :loading="loading" native-type="button" @click="submitLogin">登录</el-button>
        </el-form>
        <p v-show="mode === 'login'" class="sg-foot">
          还没有账号？<a class="sg-link strong" @click.prevent="switchMode('register')">立即注册</a>
        </p>

        <!-- 注册 -->
        <el-form v-show="mode === 'register'" ref="regFormRef" :model="regForm" :rules="regRules" label-position="top" class="sg-form" @submit.prevent>
          <el-form-item label="用户名" prop="username">
            <el-input v-model="regForm.username" placeholder="请输入用户名（作为登录账号）">
              <template #prefix>
                <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
                  <circle cx="10" cy="6.6" r="3.4" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M3.6 16.4 C5 12.6 15 12.6 16.4 16.4" fill="none" stroke="#B99B7C" stroke-width="1.6" stroke-linecap="round" />
                </svg>
              </template>
            </el-input>
          </el-form-item>
          <el-form-item label="昵称" prop="nickname">
            <el-input v-model="regForm.nickname" placeholder="请输入昵称（可选）">
              <template #prefix>
                <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
                  <circle cx="10" cy="6.6" r="3.4" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M3.6 16.4 C5 12.6 15 12.6 16.4 16.4" fill="none" stroke="#B99B7C" stroke-width="1.6" stroke-linecap="round" />
                </svg>
              </template>
            </el-input>
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="regForm.password" type="password" show-password placeholder="请输入密码（至少 6 位）">
              <template #prefix>
                <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
                  <rect x="4" y="9" width="12" height="8" rx="3" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M7 9 V7 a3 3 0 0 1 6 0 v2" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                </svg>
              </template>
            </el-input>
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="regForm.confirmPassword" type="password" show-password placeholder="请再次输入密码" @keyup.enter="submitRegister">
              <template #prefix>
                <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
                  <rect x="4" y="9" width="12" height="8" rx="3" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M7 9 V7 a3 3 0 0 1 6 0 v2" fill="none" stroke="#B99B7C" stroke-width="1.6" />
                  <path d="M8 12.5 L9.6 14 L12.6 11" fill="none" stroke="#B99B7C" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
              </template>
            </el-input>
          </el-form-item>
          <el-button type="primary" class="sg-btn sg-btn-register" :loading="loading" native-type="button" @click="submitRegister">创建账号</el-button>
        </el-form>
        <p v-show="mode === 'register'" class="sg-foot">
          已有账号？<a class="sg-link strong" @click.prevent="switchMode('login')">返回登录</a>
        </p>
      </section>
    </main>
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

const mode = ref('login')
const loading = ref(false)
const backendDown = ref(false)
const backendError = ref('')
const remember = ref(false)

const loginFormRef = ref()
const regFormRef = ref()

const loginForm = reactive({ account: '', password: '' })
const regForm = reactive({ username: '', nickname: '', password: '', confirmPassword: '' })

// 「记住我」：只记账号（用户名或邮箱），密码永不落 localStorage
const REMEMBER_KEY = 'shiguang_remember_account'

const loginRules = {
  account: [{ required: true, message: '请输入用户名或邮箱', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}
const regRules = {
  username: [
    { required: true, message: '请输入用户名（将作为登录账号）', trigger: 'blur' },
    { max: 50, message: '用户名不能超过 50 字', trigger: 'blur' }
  ],
  nickname: [{ max: 50, message: '昵称不能超过 50 字', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 50, message: '密码长度 6~50 位', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) =>
        value === regForm.password ? callback() : callback(new Error('两次输入的密码不一致')),
      trigger: 'blur'
    }
  ]
}

// 樱花瓣与星光粒子的确定性随机配置（生成一次，避免重渲染抖动）
const petals = Array.from({ length: 14 }, (_, i) => ({
  left: (i * 7.2 + Math.random() * 4).toFixed(1) + '%',
  size: Math.round(9 + Math.random() * 9) + 'px',
  dur: (9 + Math.random() * 8).toFixed(1) + 's',
  delay: (Math.random() * 12).toFixed(1) + 's',
  color: ['#F7C1C1', '#F5C4B3', '#FAD9D0'][i % 3]
}))
const sparks = Array.from({ length: 6 }, (_, i) => ({
  left: (8 + i * 16 + Math.random() * 6).toFixed(1) + '%',
  top: (10 + Math.random() * 30).toFixed(1) + '%',
  delay: (Math.random() * 4).toFixed(1) + 's'
}))

onMounted(async () => {
  const saved = localStorage.getItem(REMEMBER_KEY)
  if (saved) {
    loginForm.account = saved
    remember.value = true
  }
  try {
    await ping()
    backendDown.value = false
  } catch (e) {
    backendDown.value = true
    backendError.value = e.message || '未知错误'
  }
})

function switchMode(target) {
  mode.value = target
}

function onForgot() {
  ElMessage.info('暂未开放自助找回，请联系管理员重置密码')
}

async function submitLogin() {
  await loginFormRef.value.validate(async valid => {
    if (!valid) return
    loading.value = true
    try {
      const data = await login({ username: loginForm.account, password: loginForm.password })
      store.setAuth(data)
      if (remember.value) {
        localStorage.setItem(REMEMBER_KEY, loginForm.account)
      } else {
        localStorage.removeItem(REMEMBER_KEY)
      }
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
      await register({
        username: regForm.username,
        password: regForm.password,
        confirmPassword: regForm.confirmPassword,
        nickname: regForm.nickname
      })
      ElMessage.success('注册成功，正在自动登录')
      // 用户名即登录账号，注册后直接用用户名自动登录
      const data = await login({ username: regForm.username, password: regForm.password })
      store.setAuth(data)
      router.push('/dashboard')
    } finally {
      loading.value = false
    }
  })
}
</script>

<style scoped>
/* ========== 固定背景：奶油米水彩纸底 + 低透明度插画层 ========== */
.sg-page {
  min-height: 100vh;
  position: relative;
  overflow: hidden;
  display: flex;
  justify-content: center;
  background-color: #f7efe2;
  background-image: url('../assets/bg-shiguang.webp');
  background-size: cover;
  background-position: center;
  font-family: 'PingFang SC', 'HarmonyOS Sans SC', 'MiSans', 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif;
}
/* 背景整体压淡：不抢前景卡片 */
.sg-page::before {
  content: '';
  position: absolute;
  inset: 0;
  background: rgba(251, 245, 232, 0.34);
  pointer-events: none;
}

/* ========== 花瓣与星光 ========== */
.sg-petals {
  position: absolute;
  inset: 0;
  pointer-events: none;
  z-index: 1;
}
.petal {
  position: absolute;
  top: -4vh;
  border-radius: 100% 0 100% 0;
  opacity: 0;
  animation: petal-fall linear infinite;
}
@keyframes petal-fall {
  0% { transform: translate3d(0, -6vh, 0) rotate(0deg); opacity: 0; }
  8% { opacity: 0.75; }
  50% { transform: translate3d(4vw, 52vh, 0) rotate(185deg); opacity: 0.6; }
  100% { transform: translate3d(-3vw, 108vh, 0) rotate(330deg); opacity: 0.12; }
}
.spark {
  position: absolute;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: rgba(255, 244, 214, 0.9);
  box-shadow: 0 0 8px rgba(255, 236, 180, 0.8);
  animation: spark-twinkle 3.2s ease-in-out infinite;
}
@keyframes spark-twinkle {
  0%, 100% { opacity: 0.15; transform: scale(0.8); }
  50% { opacity: 0.85; transform: scale(1.15); }
}
@media (prefers-reduced-motion: reduce) {
  .petal, .spark { animation: none; opacity: 0; }
}

/* ========== 前景内容 ========== */
.sg-wrap {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 6vh 16px 5vh;
}

.sg-brand {
  text-align: center;
  margin-bottom: 22px;
}
.sg-logo-row {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 8px;
}
.sg-logo { width: 58px; height: 58px; }
.sg-cat { width: 34px; height: 30px; margin-bottom: 2px; }
.sg-title {
  margin: 6px 0 6px;
  font-size: 32px;
  font-weight: 500;
  letter-spacing: 6px;
  color: #5c4b3a;
  text-shadow: 0 1px 0 rgba(255, 255, 255, 0.8);
}
.sg-subtitle {
  margin: 0;
  font-size: 14px;
  letter-spacing: 2px;
  color: #8a7a66;
}

/* 卡片：奶油白半透明 + 18px 圆角 + 水彩晕染边缘 */
.sg-card {
  width: 420px;
  max-width: calc(100vw - 32px);
  background: rgba(255, 252, 244, 0.84);
  backdrop-filter: blur(6px);
  border-radius: 18px;
  padding: 24px 30px 18px;
  box-shadow:
    0 14px 34px rgba(150, 110, 80, 0.16),
    0 2px 10px rgba(150, 110, 80, 0.08),
    inset 0 0 0 1px rgba(255, 255, 255, 0.65);
}

/* Tab 药丸切换 */
.sg-tabs {
  display: flex;
  gap: 6px;
  background: #f7efe2;
  border-radius: 18px;
  padding: 5px;
  margin-bottom: 18px;
}
.sg-tab {
  flex: 1;
  height: 40px;
  border: none;
  border-radius: 14px;
  background: transparent;
  color: #8a7a66;
  font-size: 15px;
  letter-spacing: 3px;
  cursor: pointer;
  transition: background 0.2s ease, color 0.2s ease;
}
.sg-tab.active {
  background: #f08e7d;
  color: #fff;
  box-shadow: 0 4px 10px rgba(240, 142, 125, 0.35);
}

.sg-alert {
  border-radius: 14px;
  margin-bottom: 14px;
}

/* 表单：输入框统一 18px 圆角、奶油白底 */
.sg-form :deep(.el-form-item__label) {
  color: #6b5a47;
  font-size: 13px;
  padding-bottom: 4px;
}
.sg-form :deep(.el-input__wrapper) {
  border-radius: 18px;
  background: #fffdf8;
  box-shadow: 0 0 0 1.5px rgba(178, 146, 113, 0.28) inset;
  padding: 3px 14px;
  height: 46px;
}
.sg-form :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.8px rgba(240, 142, 125, 0.55) inset;
}
.sg-form :deep(.el-input__inner) {
  color: #5c4b3a;
  font-size: 14px;
}
.sg-form :deep(.el-input__inner::placeholder) {
  color: #b8a892;
}

/* 记住我 / 忘记密码行 */
.sg-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: -2px 0 14px;
}
.sg-remember :deep(.el-checkbox__label) {
  color: #8a7a66;
  font-size: 13px;
}
.sg-remember :deep(.el-checkbox__inner) {
  border-radius: 6px;
  border-color: #c9ab8b;
}

/* 按钮：18px 圆角、珊瑚粉 / 薄荷绿 */
.sg-btn {
  width: 100%;
  height: 46px;
  border: none;
  border-radius: 18px;
  font-size: 16px;
  letter-spacing: 5px;
  color: #fff;
  transition: filter 0.2s ease, transform 0.1s ease;
}
.sg-btn:hover { filter: brightness(1.05); }
.sg-btn:active { transform: translateY(1px); }
.sg-btn-login {
  background: #f08e7d;
  box-shadow: 0 6px 14px rgba(240, 142, 125, 0.4);
}
.sg-btn-register {
  background: #f08e7d;
  box-shadow: 0 6px 14px rgba(240, 142, 125, 0.4);
}

/* 卡片底部链接 */
.sg-foot {
  margin: 14px 0 2px;
  text-align: center;
  font-size: 13px;
  color: #8a7a66;
}
.sg-link {
  color: #d97b6c;
  cursor: pointer;
  text-decoration: none;
  font-size: 13px;
}
.sg-link:hover { text-decoration: underline; }
.sg-link.strong { font-weight: 500; }

@media (max-width: 480px) {
  .sg-title { font-size: 26px; letter-spacing: 4px; }
  .sg-card { padding: 20px 20px 14px; }
}
</style>
