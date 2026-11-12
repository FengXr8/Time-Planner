<template>
  <el-container style="height: 100%">
    <el-aside class="app-aside" width="210px">
      <div class="app-logo">
        <el-icon :size="20"><Clock /></el-icon>
        <span>时间规划系统</span>
      </div>
      <el-menu :default-active="activePath" router>
        <el-menu-item index="/dashboard">
          <el-icon><HomeFilled /></el-icon>
          <span>首页</span>
        </el-menu-item>
        <el-menu-item v-if="store.hasPermission('timeblock:view')" index="/time-block">
          <el-icon><Clock /></el-icon>
          <span>时间记录</span>
        </el-menu-item>
        <el-menu-item v-if="store.hasPermission('task:view')" index="/daily-task">
          <el-icon><List /></el-icon>
          <span>每日清单</span>
        </el-menu-item>
        <el-menu-item v-if="store.hasPermission('task:view')" index="/daily-calendar">
          <el-icon><Calendar /></el-icon>
          <span>打卡月历</span>
        </el-menu-item>
        <el-menu-item index="/study-plan">
          <el-icon><Notebook /></el-icon>
          <span>学习计划</span>
        </el-menu-item>
        <el-menu-item index="/stats">
          <el-icon><DataLine /></el-icon>
          <span>统计分析</span>
        </el-menu-item>
        <el-sub-menu v-if="store.hasPermission('user:list') || store.hasPermission('llm:config')" index="admin">
          <template #title>
            <el-icon><Setting /></el-icon>
            <span>系统管理</span>
          </template>
          <el-menu-item v-if="store.hasPermission('user:list')" index="/admin/users">
            <el-icon><User /></el-icon>
            <span>账号管理</span>
          </el-menu-item>
          <el-menu-item v-if="store.hasPermission('llm:config')" index="/admin/prompt-templates">
            <el-icon><Document /></el-icon>
            <span>提示词模板</span>
          </el-menu-item>
          <el-menu-item v-if="store.hasPermission('llm:config')" index="/admin/llm-logs">
            <el-icon><Tickets /></el-icon>
            <span>LLM 日志</span>
          </el-menu-item>
        </el-sub-menu>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="app-header">
        <div class="page-title">{{ currentTitle }}</div>
        <el-dropdown @command="onCommand">
          <span style="cursor: pointer; display: flex; align-items: center; gap: 6px">
            <el-icon><UserFilled /></el-icon>
            {{ store.nickname || '未登录' }}
            <el-icon><ArrowDown /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>

      <el-main class="app-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import { me } from '../api/auth'

const route = useRoute()
const router = useRouter()
const store = useUserStore()

const TITLE_MAP = {
  '/dashboard': '首页',
  '/time-block': '时间记录',
  '/daily-task': '每日清单',
  '/daily-calendar': '打卡月历',
  '/study-plan': '学习计划',
  '/plan-chat': '学习计划 / 智能创建',
  '/stats': '统计分析',
  '/admin/users': '账号管理',
  '/admin/prompt-templates': '提示词模板',
  '/admin/llm-logs': 'LLM 调用日志'
}

// 对话层没有独立菜单项，激活态回落到「学习计划」，避免侧栏高亮丢失
const activePath = computed(() => (route.path === '/plan-chat' ? '/study-plan' : route.path))
const currentTitle = computed(() => TITLE_MAP[route.path] || '首页')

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

async function onCommand(cmd) {
  if (cmd === 'logout') {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
    store.logout()
    ElMessage.success('已退出登录')
    router.push('/login')
  }
}
</script>
