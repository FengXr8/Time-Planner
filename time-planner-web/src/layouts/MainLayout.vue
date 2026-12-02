<template>
  <div class="sg-shell">
    <!-- 全局背景：奶油米水彩纸 + 插画层 + 压淡 + 花瓣（所有模块页面共用） -->
    <div class="sg-bg" aria-hidden="true">
      <div class="sg-petals">
        <span
          v-for="(p, i) in petals"
          :key="i"
          class="petal"
          :style="{
            left: p.left + '%',
            width: p.size + 'px',
            height: p.size * 0.75 + 'px',
            background: p.color,
            animationDuration: p.duration + 's',
            animationDelay: p.delay + 's'
          }"
        />
      </div>
    </div>

    <!-- 顶部精简全局导航 -->
    <header class="sg-header">
      <div class="brand" @click="router.push('/dashboard')">
        <span class="brand-book"><SgIcon name="book" :size="22" :stroke-width="1.7" /></span>
        <span class="brand-name">Time Planner</span>
        <span class="brand-cat" aria-hidden="true">
          <svg viewBox="0 0 40 40" width="34" height="34">
            <path d="M11 16 8.5 8.5 16 11" fill="#fbe3d6" stroke="#c98b5e" stroke-width="1.6" stroke-linejoin="round" />
            <path d="M29 16l2.5-7.5L24 11" fill="#fbe3d6" stroke="#c98b5e" stroke-width="1.6" stroke-linejoin="round" />
            <path d="M20 10.5c7 0 11.5 4.8 11.5 10.5S27.5 31 20 31 8.5 26.5 8.5 21 13 10.5 20 10.5z" fill="#fff7ef" stroke="#c98b5e" stroke-width="1.6" />
            <path d="M14 21c.8-1.2 2-1.2 2.8 0M23.2 21c.8-1.2 2-1.2 2.8 0" fill="none" stroke="#5b4636" stroke-width="1.5" stroke-linecap="round" />
            <path d="m19 24.5 1-1 1 1-1 1z" fill="#f3a7a3" />
            <path d="M20 25.5v1.2M20 26.7c-.8 1-2 1-2.6.4M20 26.7c.8 1 2 1 2.6.4" fill="none" stroke="#5b4636" stroke-width="1.1" stroke-linecap="round" />
            <path d="M13 24.5H8.5M13.3 26.5l-4 1M27 24.5h4.5M26.7 26.5l4 1" fill="none" stroke="#c98b5e" stroke-width="1" stroke-linecap="round" />
            <path d="M7 31c4 2.5 9.5 3.5 13 3.5S29 33.5 33 31" fill="none" stroke="#b9dfc8" stroke-width="2.2" stroke-linecap="round" />
          </svg>
        </span>
      </div>

      <div class="search">
        <SgIcon name="search" :size="18" class="search-icon" />
        <input v-model="keyword" type="text" placeholder="搜索任务或计划" @keydown.enter="onSearch" />
      </div>

      <div class="actions">
        <button class="icon-btn" title="查看待办" @click="router.push('/daily-task')">
          <SgIcon name="bell" :size="22" :stroke-width="1.6" />
        </button>
        <el-dropdown trigger="click" popper-class="sg-dropdown" @command="onCommand">
          <button class="avatar-btn">
            <span class="avatar">{{ initial }}</span>
            <SgIcon name="chevron-down" :size="14" />
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item disabled>
                <span class="who">{{ store.nickname || '未登录' }}</span>
              </el-dropdown-item>
              <el-dropdown-item command="logout" divided>
                <SgIcon name="logout" :size="16" />
                <span>退出登录</span>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>

    <!-- 左侧菜单 -->
    <aside class="sg-aside">
      <nav class="menu">
        <a
          v-for="m in visibleMenus"
          :key="m.path"
          class="menu-item"
          :class="{ active: activePath === m.path }"
          @click="router.push(m.path)"
        >
          <span class="menu-icon"><SgIcon :name="m.icon" :size="20" /></span>
          <span>{{ m.label }}</span>
        </a>

        <template v-if="adminMenus.length">
          <a class="menu-item" :class="{ open: adminOpen }" @click="adminOpen = !adminOpen">
            <span class="menu-icon"><SgIcon name="gear" :size="20" /></span>
            <span>系统管理</span>
            <SgIcon name="chevron-down" :size="14" class="arrow" />
          </a>
          <div v-show="adminOpen" class="sub-menu">
            <a
              v-for="m in adminMenus"
              :key="m.path"
              class="menu-item sub"
              :class="{ active: activePath === m.path }"
              @click="router.push(m.path)"
            >
              <span class="menu-icon"><SgIcon :name="m.icon" :size="17" /></span>
              <span>{{ m.label }}</span>
            </a>
          </div>
        </template>
      </nav>

      <!-- 侧边栏底部小花藤蔓 -->
      <svg class="vine" viewBox="0 0 200 90" aria-hidden="true">
        <path d="M-10 80c30-6 46-28 62-40s40-14 58-6 34 30 40 40 20 14 60 12" fill="none" stroke="#9cc9a8" stroke-width="2" stroke-linecap="round" />
        <path d="M52 40c-8-8-16-6-18 0s6 10 18 0zM112 34c6-8 14-8 16-2s-6 10-16 2z" fill="#b9dfc8" stroke="#8cc9a8" stroke-width="1.2" />
        <g v-for="(f, i) in flowers" :key="i" :transform="`translate(${f.x} ${f.y})`">
          <circle v-for="k in 5" :key="k" cx="0" cy="-5" r="3.2" :fill="f.c" :transform="`rotate(${(k - 1) * 72})`" />
          <circle r="2" fill="#f6c98c" />
        </g>
      </svg>
    </aside>

    <main class="sg-main">
      <router-view />
    </main>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import { me } from '../api/auth'
import SgIcon from '../components/sg/SgIcon.vue'

const route = useRoute()
const router = useRouter()
const store = useUserStore()

// 普通用户六项菜单；permission 与路由 meta 一致，无权限则不显示
const MENUS = [
  { path: '/dashboard', label: '首页', icon: 'home' },
  { path: '/time-block', label: '时间记录', icon: 'clock', permission: 'timeblock:view' },
  { path: '/daily-task', label: '任务待办', icon: 'list', permission: 'task:view' },
  { path: '/daily-calendar', label: '打卡日历', icon: 'calendar', permission: 'task:view' },
  { path: '/study-plan', label: '学习计划', icon: 'notebook', permission: 'plan:view' },
  { path: '/stats', label: '统计分析', icon: 'chart' }
]

// 系统管理：按权限显隐，管理员不丢入口
const ADMIN_MENUS = [
  { path: '/admin/users', label: '账号管理', icon: 'user', permission: 'user:list' },
  { path: '/admin/prompt-templates', label: '提示词模板', icon: 'doc', permission: 'llm:config' },
  { path: '/admin/llm-logs', label: 'LLM 日志', icon: 'ticket', permission: 'llm:config' }
]

const visibleMenus = computed(() => MENUS.filter(m => !m.permission || store.hasPermission(m.permission)))
const adminMenus = computed(() => ADMIN_MENUS.filter(m => store.hasPermission(m.permission)))

// 对话层没有独立菜单项，激活态回落到「学习计划」，避免侧栏高亮丢失
const activePath = computed(() => (route.path === '/plan-chat' ? '/study-plan' : route.path))
const isAdminRoute = computed(() => route.path.startsWith('/admin'))
const adminOpen = ref(isAdminRoute.value)
watch(isAdminRoute, v => {
  if (v) adminOpen.value = true
})

const keyword = ref('')
const initial = computed(() => (store.nickname || 'U').slice(0, 1).toUpperCase())

// 老 token（RBAC 上线前签发，或签发于某批权限种子之前）的角色/权限快照不完整，
// 进入主框架时自动补全一次，避免菜单按过期快照误判为无权限而隐藏
onMounted(async () => {
  if (store.isLogin && (store.roles.length === 0 || store.permissions.length === 0)) {
    try {
      store.setAuth(await me())
    } catch {
      store.logout()
      router.push('/login')
    }
  }
})

function onSearch() {
  const q = keyword.value.trim()
  if (!q) return
  router.push({ path: '/daily-task', query: { q } })
}

async function onCommand(cmd) {
  if (cmd === 'logout') {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
    store.logout()
    ElMessage.success('已退出登录')
    router.push('/login')
  }
}

// 花瓣：固定种子派生，位置/大小/时长稳定，负延迟让画面一开始就有花瓣在飘
const PETAL_COLORS = ['#f7c1c9', '#f9d3d8', '#f3a7b5', '#fbe0e4']
const petals = Array.from({ length: 18 }, (_, i) => ({
  left: (i * 37 + 5) % 100,
  delay: -((i * 7) % 14) - (i % 3),
  duration: 12 + ((i * 3) % 9),
  size: 8 + ((i * 5) % 7),
  color: PETAL_COLORS[i % 4]
}))

const FLOWER_COLORS = ['#f3a7a3', '#f8cdbc', '#f7c1c9', '#cdbfe6']
const flowers = [
  { x: 30, y: 70, c: FLOWER_COLORS[0] },
  { x: 58, y: 42, c: FLOWER_COLORS[1] },
  { x: 96, y: 24, c: FLOWER_COLORS[2] },
  { x: 148, y: 38, c: FLOWER_COLORS[0] },
  { x: 178, y: 56, c: FLOWER_COLORS[3] }
]
</script>

<style scoped>
.sg-shell {
  position: relative;
  z-index: 1;
  min-height: 100vh;
  color: var(--sg-brown);
  font-family: var(--sg-font);
}

/* ---------- 背景 ---------- */
.sg-bg {
  position: fixed;
  inset: 0;
  z-index: 0;
  background-color: var(--sg-cream);
  overflow: hidden;
}

.sg-bg::before {
  content: '';
  position: absolute;
  inset: 0;
  background: url('../assets/bg-home.webp') center 70% / cover no-repeat;
}

.sg-bg::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image: linear-gradient(rgba(247, 239, 226, 0.42), rgba(247, 239, 226, 0.42)),
    url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='220' height='220'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.85' numOctaves='3' stitchTiles='stitch'/%3E%3CfeColorMatrix values='0 0 0 0 0.5 0 0 0 0 0.4 0 0 0 0 0.3 0 0 0 0.07 0'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E");
}

.sg-bg .sg-petals {
  position: absolute;
  inset: 0;
}

/* ---------- 顶栏 ---------- */
.sg-header {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 16px;
  height: 64px;
  padding: 0 24px;
  background: rgba(255, 251, 244, 0.62);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  border-bottom: 1px solid rgba(91, 70, 54, 0.08);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  user-select: none;
}

.brand-book {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  color: var(--sg-tangerine-deep);
  background: rgba(246, 201, 140, 0.28);
  border-radius: 50% 46% 50% 48%;
}

.brand-name {
  font-family: var(--sg-font-round);
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 0.3px;
  color: var(--sg-brown);
}

.brand-cat {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  margin-left: 2px;
  background: rgba(255, 255, 255, 0.55);
  border-radius: 50%;
}

.search {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 0 1 380px;
  height: 40px;
  margin: 0 auto;
  padding: 0 16px;
  background: rgba(255, 255, 255, 0.72);
  border: 1.5px solid rgba(91, 70, 54, 0.12);
  border-radius: var(--sg-radius);
  color: var(--sg-brown-3);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.search:focus-within {
  border-color: var(--sg-coral-deep);
  box-shadow: 0 0 0 3px rgba(243, 167, 163, 0.18);
}

.search input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  background: transparent;
  font-size: 14px;
  color: var(--sg-brown);
}

.search input::placeholder {
  color: var(--sg-brown-3);
}

.actions {
  display: flex;
  align-items: center;
  gap: 14px;
}

.icon-btn {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border: 1.5px solid transparent;
  border-radius: var(--sg-radius);
  background: transparent;
  color: var(--sg-brown-2);
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.icon-btn:hover {
  background: rgba(243, 167, 163, 0.22);
  color: var(--sg-coral-deep);
}

.avatar-btn {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 2px 6px 2px 2px;
  border: none;
  border-radius: var(--sg-radius);
  background: transparent;
  color: var(--sg-brown-2);
  cursor: pointer;
}

.avatar {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  font-family: var(--sg-font-round);
  font-size: 16px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, var(--sg-coral), var(--sg-tangerine));
  border: 2px solid rgba(255, 255, 255, 0.8);
  border-radius: 50%;
  box-shadow: 0 2px 8px rgba(232, 141, 136, 0.3);
}

/* ---------- 侧栏 ---------- */
.sg-aside {
  position: fixed;
  top: 64px;
  left: 0;
  bottom: 0;
  z-index: 15;
  width: 216px;
  padding: 18px 14px 0;
  background: rgba(255, 251, 244, 0.7);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  border-right: 1px solid rgba(91, 70, 54, 0.08);
  overflow-y: auto;
  scrollbar-width: none;
}

.sg-aside::-webkit-scrollbar {
  display: none;
}

.menu {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.menu-item {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 44px;
  padding: 0 14px;
  border-radius: 14px;
  color: var(--sg-brown-3);
  font-size: 14px;
  cursor: pointer;
  user-select: none;
  transition: background 0.15s ease, color 0.15s ease;
}

.menu-item .menu-icon {
  display: grid;
  place-items: center;
  color: var(--sg-brown-3);
  transition: color 0.15s ease;
}

.menu-item:hover {
  background: rgba(185, 223, 200, 0.28);
  color: var(--sg-brown);
}

.menu-item:hover .menu-icon {
  color: var(--sg-mint-deep);
}

.menu-item.active {
  background: var(--sg-mint);
  color: var(--sg-brown);
  font-weight: 700;
  box-shadow: 0 3px 10px rgba(140, 201, 168, 0.25);
}

.menu-item.active .menu-icon {
  color: #5f9f7d;
}

.menu-item .arrow {
  margin-left: auto;
  transition: transform 0.2s ease;
}

.menu-item.open .arrow {
  transform: rotate(180deg);
}

.sub-menu {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-left: 14px;
}

.menu-item.sub {
  height: 40px;
  font-size: 13.5px;
}

.vine {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  width: 100%;
  height: 90px;
  pointer-events: none;
}

/* ---------- 内容区 ---------- */
.sg-main {
  margin-left: 216px;
  padding: 84px 26px 32px;
  min-height: 100vh;
}

@media (max-width: 900px) {
  .search {
    flex-basis: 200px;
  }

  .brand-name {
    display: none;
  }
}
</style>

<style>
/* 下拉面板挂在 body 下，需全局样式 */
.sg-dropdown.el-popper {
  border: 1.5px solid rgba(91, 70, 54, 0.1) !important;
  border-radius: var(--sg-radius) !important;
  background: var(--sg-card-solid) !important;
  box-shadow: 0 10px 28px rgba(120, 90, 60, 0.14) !important;
  font-family: var(--sg-font) !important;
}

.sg-dropdown .el-dropdown-menu__item {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 4px 8px;
  border-radius: 12px;
  color: var(--sg-brown) !important;
  font-size: 14px;
}

.sg-dropdown .el-dropdown-menu__item:not(.is-disabled):hover {
  background: rgba(243, 167, 163, 0.22) !important;
  color: var(--sg-coral-deep) !important;
}

.sg-dropdown .el-dropdown-menu__item.is-disabled {
  opacity: 1;
  cursor: default;
}

.sg-dropdown .who {
  font-weight: 700;
  font-family: var(--sg-font-round);
}

.sg-dropdown .el-dropdown-menu__item--divided {
  margin-top: 6px;
}

.sg-dropdown .el-dropdown-menu__item--divided::before {
  background: rgba(91, 70, 54, 0.1) !important;
}
</style>
