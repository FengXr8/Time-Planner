import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

const KEY_TOKEN = 'tp_token'
const KEY_USER_ID = 'tp_user_id'
const KEY_NICKNAME = 'tp_nickname'
const KEY_ROLES = 'tp_roles'
const KEY_PERMISSIONS = 'tp_permissions'

function readJson(key) {
  try {
    return JSON.parse(localStorage.getItem(key) || '[]')
  } catch {
    return []
  }
}

export const useUserStore = defineStore('user', () => {
  const token = ref(localStorage.getItem(KEY_TOKEN) || '')
  const userId = ref(Number(localStorage.getItem(KEY_USER_ID) || 0))
  const nickname = ref(localStorage.getItem(KEY_NICKNAME) || '')
  const roles = ref(readJson(KEY_ROLES))
  const permissions = ref(readJson(KEY_PERMISSIONS))

  const isLogin = computed(() => !!token.value)
  const isAdmin = computed(() => roles.value.includes('ROLE_ADMIN'))

  function hasPermission(code) {
    return permissions.value.includes(code)
  }

  function setAuth(data) {
    token.value = data.token
    userId.value = data.userId
    nickname.value = data.nickname
    roles.value = data.roles || []
    permissions.value = data.permissions || []
    localStorage.setItem(KEY_TOKEN, data.token)
    localStorage.setItem(KEY_USER_ID, String(data.userId))
    localStorage.setItem(KEY_NICKNAME, data.nickname)
    localStorage.setItem(KEY_ROLES, JSON.stringify(roles.value))
    localStorage.setItem(KEY_PERMISSIONS, JSON.stringify(permissions.value))
  }

  function logout() {
    token.value = ''
    userId.value = 0
    nickname.value = ''
    roles.value = []
    permissions.value = []
    localStorage.removeItem(KEY_TOKEN)
    localStorage.removeItem(KEY_USER_ID)
    localStorage.removeItem(KEY_NICKNAME)
    localStorage.removeItem(KEY_ROLES)
    localStorage.removeItem(KEY_PERMISSIONS)
  }

  return { token, userId, nickname, roles, permissions, isLogin, isAdmin, hasPermission, setAuth, logout }
})
