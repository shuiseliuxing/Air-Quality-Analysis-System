import { defineStore } from 'pinia'
import { ref } from 'vue'
import { getAuthItem, setAuth, clearAuth } from '../utils/authStorage'

export const useUserStore = defineStore('user', () => {
  const token = ref(getAuthItem('token') || '')
  const username = ref(getAuthItem('username') || '')
  const role = ref(getAuthItem('role') || '')
  const userId = ref(getAuthItem('userId') || '')
  const firstLogin = ref(getAuthItem('firstLogin') === 'true')

  function setUser(data) {
    token.value = data.token
    username.value = data.username
    role.value = data.role
    userId.value = String(data.userId)
    firstLogin.value = data.firstLogin
    setAuth(data)
  }

  function logout() {
    token.value = ''
    username.value = ''
    role.value = ''
    userId.value = ''
    firstLogin.value = false
    clearAuth()
  }

  return { token, username, role, userId, firstLogin, setUser, logout }
})
