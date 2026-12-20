<template>
  <el-container style="min-height: 100vh">
    <el-aside width="200px" style="background: #304156">
      <div class="logo">AQAS</div>
      <el-menu :default-active="route.path" background-color="#304156" text-color="#bfcbd9" active-text-color="#409eff" router>
        <el-menu-item index="/chat"><el-icon><ChatDotRound /></el-icon><span>智能对话</span></el-menu-item>
        <el-menu-item index="/data-analysis"><el-icon><DataAnalysis /></el-icon><span>数据分析</span></el-menu-item>
        <el-menu-item index="/reports"><el-icon><Document /></el-icon><span>预警报告</span></el-menu-item>
        <el-menu-item index="/history"><el-icon><Clock /></el-icon><span>历史记录</span></el-menu-item>
        <el-menu-item index="/profile"><el-icon><User /></el-icon><span>个人中心</span></el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header style="background: #fff; display: flex; align-items: center; justify-content: flex-end; box-shadow: 0 1px 4px rgba(0,0,0,0.08)">
        <el-badge :value="unread" :max="99" :hidden="unread === 0" style="margin-right: 20px">
          <el-button text circle @click="openDrawer"><el-icon :size="18"><Bell /></el-icon></el-button>
        </el-badge>
        <span style="margin-right: 16px; color: #666">{{ userStore.username }}</span>
        <el-button type="danger" text @click="handleLogout">退出登录</el-button>
      </el-header>
      <el-main style="background: #f5f7fa; padding: 20px">
        <!-- 缓存对话/分析页：切菜单不卸载组件，SSE 流不中断，切回可见实时进度 -->
        <router-view v-slot="{ Component }">
          <keep-alive :include="['Chat', 'DataAnalysis']">
            <component :is="Component" />
          </keep-alive>
        </router-view>
      </el-main>
    </el-container>

    <el-drawer v-model="drawerVisible" size="380px">
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center; width: 100%">
          <span style="font-weight: bold">预警报告</span>
          <el-button link type="primary" :disabled="unread === 0" @click="handleMarkAllRead">全部已读</el-button>
        </div>
      </template>
      <div v-loading="notifLoading">
        <el-empty v-if="!notifications.length" description="暂无报告" />
        <div v-for="n in notifications" :key="n.id" class="notif-item" :class="{ unread: !n.isRead && n.status === 'done' }" @click="handleOpenReport(n)">
          <div class="notif-msg">
            {{ n.title }}
            <el-tag :type="sourceType(n.triggerSource)" size="small" style="margin-left: 6px">{{ sourceText(n.triggerSource) }}</el-tag>
            <el-tag v-if="n.status !== 'done'" :type="n.status === 'failed' ? 'danger' : 'info'" size="small" style="margin-left: 4px">{{ n.status === 'failed' ? '失败' : '生成中' }}</el-tag>
          </div>
          <div class="notif-time">
            {{ formatTime(n.createdAt) }}
            <span v-if="!n.isRead && n.status === 'done'" class="unread-dot"></span>
          </div>
        </div>
      </div>
    </el-drawer>
  </el-container>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ChatDotRound, Clock, User, DataAnalysis, Bell, Document } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { getReports, getUnreadCount, markRead, markAllRead } from '../api/report'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const unread = ref(0)
const drawerVisible = ref(false)
const notifications = ref([])
const notifLoading = ref(false)
let pollTimer = null

function formatTime(t) { return t ? t.replace('T', ' ').slice(0, 16) : '' }
function sourceText(s) { return { manual: '手动', login: '登录', auto: '定时', subscribe: '订阅' }[s] || s }
function sourceType(s) { return { manual: 'primary', login: 'success', auto: 'warning', subscribe: 'success' }[s] || 'info' }

async function loadUnread() {
  try {
    const res = await getUnreadCount()
    unread.value = res.data.count
  } catch { /* 轮询静默失败 */ }
}

async function loadNotifications() {
  notifLoading.value = true
  try {
    const res = await getReports(1, 20)
    notifications.value = res.data.list || []
  } catch { /* request.js 已统一提示 */ } finally {
    notifLoading.value = false
  }
}

function openDrawer() {
  drawerVisible.value = true
  loadNotifications()
}

async function handleOpenReport(n) {
  drawerVisible.value = false
  if (!n.isRead && n.status === 'done') {
    try {
      await markRead(n.id)
      n.isRead = true
      unread.value = Math.max(0, unread.value - 1)
    } catch { /* request.js 已统一提示 */ }
  }
  router.push(`/report/${n.id}`)
}

async function handleMarkAllRead() {
  try {
    await markAllRead()
    notifications.value.forEach(n => { n.isRead = true })
    unread.value = 0
  } catch { /* request.js 已统一提示 */ }
}

function handleLogout() {
  userStore.logout()
  router.push('/login')
}

// 详情页标记已读后广播，铃铛角标与抽屉列表即时同步
function handleReportRefresh() {
  loadUnread()
  if (drawerVisible.value) loadNotifications()
}

onMounted(() => {
  loadUnread()
  // 60s 未读轮询同时是后端在线心跳（认证过滤器节流写 last_active_at），驱动在线定时报告
  pollTimer = setInterval(loadUnread, 60000)
  window.addEventListener('aqas:report-refresh', handleReportRefresh)
})
onUnmounted(() => {
  clearInterval(pollTimer)
  window.removeEventListener('aqas:report-refresh', handleReportRefresh)
})
</script>

<style scoped>
.logo { color: #fff; font-size: 20px; font-weight: bold; text-align: center; padding: 20px 0; letter-spacing: 2px; }
.el-menu { border-right: none; }
.notif-item { padding: 12px; border-bottom: 1px solid #f0f0f0; cursor: pointer; }
.notif-item:hover { background: #f5f7fa; }
.notif-item.unread { background: #ecf5ff; }
.notif-msg { font-size: 13px; line-height: 1.6; color: #333; }
.notif-time { font-size: 12px; color: #999; margin-top: 6px; display: flex; align-items: center; gap: 6px; }
.unread-dot { width: 6px; height: 6px; border-radius: 50%; background: #f56c6c; display: inline-block; }
</style>
