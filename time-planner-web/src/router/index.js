import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import MainLayout from '../layouts/MainLayout.vue'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/LoginView.vue') },
  {
    path: '/',
    component: MainLayout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('../views/DashboardView.vue'),
        meta: { title: '首页', icon: 'HomeFilled' }
      },
      {
        path: 'time-block',
        name: 'time-block',
        component: () => import('../views/TimeBlockView.vue'),
        meta: { title: '时间记录', icon: 'Clock', permission: 'timeblock:view' }
      },
      {
        path: 'daily-task',
        name: 'daily-task',
        component: () => import('../views/DailyTaskView.vue'),
        meta: { title: '每日清单', icon: 'List', permission: 'task:view' }
      },
      {
        path: 'daily-calendar',
        name: 'daily-calendar',
        component: () => import('../views/DailyCalendarView.vue'),
        meta: { title: '打卡热力日历', icon: 'Calendar', permission: 'task:view' }
      },
      {
        path: 'study-plan',
        name: 'study-plan',
        component: () => import('../views/StudyPlanView.vue'),
        meta: { title: '学习计划', icon: 'Notebook', permission: 'plan:view' }
      },
      {
        // 模块 D 对话层：与「学习计划」平级，入口在列表页头部（菜单不新增一级项，避免重复）
        path: 'plan-chat',
        name: 'plan-chat',
        component: () => import('../views/plan/PlanChatView.vue'),
        meta: { title: '智能创建', icon: 'ChatDotRound', permission: 'plan:create' }
      },
      {
        path: 'stats',
        name: 'stats',
        component: () => import('../views/StatsView.vue'),
        meta: { title: '统计分析', icon: 'DataLine' }
      },
      {
        path: 'admin/users',
        name: 'admin-users',
        component: () => import('../views/AdminUsersView.vue'),
        meta: { title: '账号管理', icon: 'User', permission: 'user:list' }
      },
      {
        path: 'admin/prompt-templates',
        name: 'admin-prompt-templates',
        component: () => import('../views/PromptTemplateView.vue'),
        meta: { title: '提示词模板', icon: 'Document', permission: 'llm:config' }
      },
      {
        path: 'admin/llm-logs',
        name: 'admin-llm-logs',
        component: () => import('../views/LlmLogView.vue'),
        meta: { title: 'LLM 日志', icon: 'Tickets', permission: 'llm:config' }
      }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/dashboard' }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(to => {
  const store = useUserStore()
  if (to.path !== '/login' && !store.isLogin) {
    return { path: '/login' }
  }
  if (to.path === '/login' && store.isLogin) {
    return { path: '/dashboard' }
  }
  // 前端按权限拦截（真正的校验在后端拦截器，这里只是提前拦一道）
  const need = to.meta?.permission
  if (need && !store.hasPermission(need)) {
    ElMessage.warning('当前账号没有访问该页面的权限')
    return { path: '/dashboard' }
  }
})

export default router
