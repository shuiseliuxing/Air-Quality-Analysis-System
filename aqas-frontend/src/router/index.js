import { createRouter, createWebHistory } from 'vue-router'
import { getAuthItem } from '../utils/authStorage'

const routes = [
  { path: '/login', name: 'Login', component: () => import('../views/Login.vue') },
  { path: '/register', name: 'Register', component: () => import('../views/Register.vue') },
  {
    path: '/',
    component: () => import('../views/Layout.vue'),
    redirect: '/chat',
    children: [
      { path: 'chat', name: 'Chat', component: () => import('../views/Chat.vue') },
      { path: 'data-analysis', name: 'DataAnalysis', component: () => import('../views/DataAnalysis.vue') },
      { path: 'reports', name: 'Reports', component: () => import('../views/WarningReport.vue') },
      { path: 'report/:id', name: 'ReportDetail', component: () => import('../views/ReportDetail.vue') },
      { path: 'analysis/:id?', name: 'Analysis', component: () => import('../views/AnalysisResult.vue') },
      { path: 'history', name: 'History', component: () => import('../views/History.vue') },
      { path: 'profile', name: 'Profile', component: () => import('../views/Profile.vue') }
    ]
  },
  {
    path: '/admin',
    component: () => import('../views/admin/AdminLayout.vue'),
    redirect: '/admin/dashboard',
    children: [
      { path: 'dashboard', name: 'Dashboard', component: () => import('../views/admin/Dashboard.vue') },
      { path: 'users', name: 'UserManage', component: () => import('../views/admin/UserManage.vue') },
      { path: 'review-overview', name: 'ReviewOverview', component: () => import('../views/admin/ReviewOverview.vue') },
      { path: 'knowledge', name: 'KnowledgeManage', component: () => import('../views/admin/KnowledgeManage.vue') },
      { path: 'review-content', name: 'ContentReview', component: () => import('../views/admin/ContentReview.vue') },
      { path: 'review-logs', name: 'ReviewLogs', component: () => import('../views/admin/ReviewLogs.vue') },
      { path: 'config', name: 'SystemConfig', component: () => import('../views/admin/SystemConfig.vue') }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

const REVIEWER_PATHS = ['/admin/review-overview', '/admin/knowledge', '/admin/review-content', '/admin/review-logs']

router.beforeEach((to, from, next) => {
  const token = getAuthItem('token')
  const role = getAuthItem('role')
  if (to.path === '/login' || to.path === '/register') {
    document.title = 'AQAS 空气质量预警系统'
    next()
  } else if (!token) {
    next('/login')
  } else if (to.path.startsWith('/admin')) {
    if (role === 'ADMIN') {
      document.title = 'AQAS 管理端'
      next()
    } else if (role === 'REVIEWER') {
      document.title = 'AQAS 审核端'
      next(REVIEWER_PATHS.includes(to.path) ? undefined : '/admin/review-overview')
    } else {
      next('/chat')
    }
  } else if (role === 'REVIEWER') {
    next('/admin/review-overview')
  } else {
    document.title = role === 'ADMIN' ? 'AQAS 用户视角 (管理员)' : 'AQAS 用户端'
    next()
  }
})

export default router
