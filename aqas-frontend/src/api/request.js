import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'
import { getAuthItem, clearAuth } from '../utils/authStorage'

const request = axios.create({
  baseURL: '/api',
  timeout: 60000
})

request.interceptors.request.use(config => {
  const token = getAuthItem('token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  response => {
    const res = response.data
    if (res.code !== 200 && res.code !== 2001 && res.code !== 2002) {
      // 只有真正的401未授权错误才触发登出
      if (res.code === 401) {
        ElMessage.error(res.message || '登录已过期，请重新登录')
        clearAuth()
        router.push('/login')
        return Promise.reject(new Error(res.message))
      }
      // 其他错误只显示提示，不登出
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message))
    }
    return res
  },
  error => {
    // HTTP状态码401才触发登出
    if (error.response?.status === 401) {
      ElMessage.error('登录已过期，请重新登录')
      clearAuth()
      router.push('/login')
    } else if (error.response?.status === 403) {
      ElMessage.error('权限不足')
    } else {
      ElMessage.error(error.message || '网络错误')
    }
    return Promise.reject(error)
  }
)

export default request
