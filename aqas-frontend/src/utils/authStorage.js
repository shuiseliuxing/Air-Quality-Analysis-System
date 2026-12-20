// 登录态存于 sessionStorage（按浏览器标签页/窗口独立隔离），
// 允许同一浏览器同时打开并登录用户端、审核端、管理端而互不覆盖。
const AUTH_KEYS = ['token', 'username', 'role', 'userId', 'firstLogin']

export function getAuthItem(key) {
  return sessionStorage.getItem(key)
}

export function setAuth(data) {
  sessionStorage.setItem('token', data.token || '')
  sessionStorage.setItem('username', data.username || '')
  sessionStorage.setItem('role', data.role || '')
  sessionStorage.setItem('userId', String(data.userId ?? ''))
  sessionStorage.setItem('firstLogin', String(Boolean(data.firstLogin)))
}

export function clearAuth() {
  for (const key of AUTH_KEYS) {
    sessionStorage.removeItem(key)
  }
}
