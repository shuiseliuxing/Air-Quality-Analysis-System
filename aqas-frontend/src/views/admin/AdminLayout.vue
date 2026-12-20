<template>
  <el-container style="min-height: 100vh">
    <el-aside width="210px" style="background: #304156">
      <div class="logo">{{ userStore.role === 'ADMIN' ? 'AQAS 管理端' : 'AQAS 审核端' }}</div>
      <el-menu :default-active="route.path" background-color="#304156" text-color="#bfcbd9" active-text-color="#409eff" router>
        <el-menu-item v-if="userStore.role === 'ADMIN'" index="/admin/dashboard">
          <el-icon><TrendCharts /></el-icon><span>数据统计</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.role === 'REVIEWER'" index="/admin/review-overview">
          <el-icon><DataAnalysis /></el-icon><span>审核概览</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.role === 'ADMIN'" index="/admin/users">
          <el-icon><User /></el-icon><span>用户管理</span>
        </el-menu-item>
        <el-menu-item index="/admin/knowledge">
          <el-icon><Document /></el-icon><span>知识库质检</span>
        </el-menu-item>
        <el-menu-item index="/admin/review-content">
          <el-icon><Finished /></el-icon><span>报告与分析复核</span>
        </el-menu-item>
        <el-menu-item index="/admin/review-logs">
          <el-icon><List /></el-icon><span>审核日志</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.role === 'ADMIN'" index="/admin/config">
          <el-icon><Setting /></el-icon><span>系统配置</span>
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header style="background: #fff; display: flex; align-items: center; justify-content: flex-end; box-shadow: 0 1px 4px rgba(0,0,0,0.08)">
        <el-tag :type="userStore.role === 'ADMIN' ? 'danger' : 'success'" size="small" style="margin-right: 10px">
          {{ userStore.role === 'ADMIN' ? '管理员' : '审核员' }}
        </el-tag>
        <span style="margin-right: 16px; color: #303133; font-weight: 500">{{ userStore.username }}</span>
        <el-button type="danger" text @click="handleLogout">退出登录</el-button>
      </el-header>
      <el-main style="background: #f5f7fa; padding: 20px">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { useRoute, useRouter } from 'vue-router'
import { TrendCharts, DataAnalysis, User, Document, Finished, List, Setting } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

function handleLogout() {
  userStore.logout()
  router.push('/login')
}
</script>

<style scoped>
.logo { color: #fff; font-size: 18px; font-weight: bold; text-align: center; padding: 20px 0; letter-spacing: 2px; }
.el-menu { border-right: none; }
</style>
