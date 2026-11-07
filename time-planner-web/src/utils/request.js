import axios from 'axios'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import router from '../router'

const request = axios.create({
  baseURL: '/api',
  timeout: 15000
})

request.interceptors.request.use(config => {
  const store = useUserStore()
  if (store.token) {
    config.headers.Authorization = `Bearer ${store.token}`
  }
  return config
})

request.interceptors.response.use(
  response => {
    // 文件下载：直接返回 Blob，不走统一 JSON 解析
    if (response.config.responseType === 'blob') {
      return response.data
    }
    const body = response.data
    // 后端统一响应体：{ code, message, data }，code=0 为成功
    if (body && body.code === 0) {
      return body.data
    }
    // silentError：调用方自行处理（对话层的 409 CAS 冲突需要静默重绘，不能弹“请求失败”）
    if (!response.config?.silentError) {
      ElMessage.error(body?.message || '请求失败')
    }
    return Promise.reject(new Error(body?.message || '请求失败'))
  },
  error => {
    const status = error.response?.status
    if (status === 401) {
      const store = useUserStore()
      store.logout()
      router.push('/login')
      ElMessage.warning('登录已过期，请重新登录')
    } else if (error.config?.silentError) {
      // 调用方自行提示；401 仍走上一步强制登出，保证权限失效不会被静默吞掉
    } else if (status === 403) {
      ElMessage.error(error.response?.data?.message || '无访问权限')
    } else if (error.code === 'ECONNABORTED') {
      ElMessage.error('请求超时，请检查后端服务是否已启动')
    } else {
      ElMessage.error(`网络异常，无法连接后端服务（${error.message}）`)
    }
    return Promise.reject(error)
  }
)

export default request
