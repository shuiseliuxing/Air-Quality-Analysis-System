<template>
  <el-card>
    <template #header>
      <div style="display: flex; justify-content: space-between; align-items: center">
        <span>用户管理</span>
        <el-input v-model="keyword" placeholder="搜索用户名/城市" style="width: 250px" @keyup.enter="loadUsers" clearable @clear="loadUsers">
          <template #append><el-button @click="loadUsers"><el-icon><Search /></el-icon></el-button></template>
        </el-input>
      </div>
    </template>
    <el-table :data="users" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="username" label="用户名" width="150" />
      <el-table-column prop="role" label="角色" width="100">
        <template #default="{ row }"><el-tag :type="roleTagType(row.role)" size="small">{{ roleLabel(row.role) }}</el-tag></template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }"><el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '正常' : '禁用' }}</el-tag></template>
      </el-table-column>
      <el-table-column prop="city" label="城市" width="120">
        <template #default="{ row }">{{ cityLabel(row.city) || '--' }}</template>
      </el-table-column>
      <el-table-column prop="createdAt" label="注册时间" width="180">
        <template #default="{ row }">{{ new Date(row.createdAt).toLocaleString('zh-CN') }}</template>
      </el-table-column>
      <el-table-column prop="lastLoginAt" label="最后登录" width="180">
        <template #default="{ row }">{{ row.lastLoginAt ? new Date(row.lastLoginAt).toLocaleString('zh-CN') : '--' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="260">
        <template #default="{ row }">
          <el-tooltip content="不能禁用当前登录账号" placement="top" :disabled="String(row.id) !== String(userStore.userId) || row.status !== 1">
            <span style="margin-right: 8px">
              <el-button :type="row.status === 1 ? 'warning' : 'success'" size="small" :disabled="String(row.id) === String(userStore.userId) && row.status === 1" @click="toggleStatus(row)">{{ row.status === 1 ? '禁用' : '启用' }}</el-button>
            </span>
          </el-tooltip>
          <el-button type="primary" size="small" @click="handleReset(row)">重置密码</el-button>
          <el-button v-if="row.role === 'USER'" type="danger" size="small" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div style="margin-top: 16px; display: flex; justify-content: flex-end">
      <el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="total, prev, pager, next" @current-change="loadUsers" />
    </div>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { getUsers, updateUserStatus, resetPassword, deleteUser } from '../../api/admin'
import { cityLabel } from '../../utils/city'
import { useUserStore } from '../../stores/user'

const userStore = useUserStore()

const users = ref([])
const loading = ref(false)
const keyword = ref('')
const page = ref(1)
const total = ref(0)
const roleLabel = r => r === 'ADMIN' ? '管理员' : r === 'REVIEWER' ? '审核员' : '普通用户'
const roleTagType = r => r === 'ADMIN' ? 'danger' : r === 'REVIEWER' ? 'warning' : 'info'

onMounted(() => { loadUsers() })

async function loadUsers() {
  loading.value = true
  try {
    const res = await getUsers({ page: page.value, size: 10, keyword: keyword.value })
    users.value = res.data.list
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

async function toggleStatus(row) {
  const newStatus = row.status === 1 ? 0 : 1
  await updateUserStatus(row.id, newStatus)
  ElMessage.success('操作成功')
  loadUsers()
}

async function handleReset(row) {
  let value
  try {
    ({ value } = await ElMessageBox.prompt(`重置用户 ${row.username} 的密码`, '重置密码', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      inputType: 'password',
      inputPlaceholder: '留空则重置为默认密码 123456',
      inputValidator: (val) => (!val || (val.length >= 6 && val.length <= 30)) ? true : '密码长度需为 6-30 位'
    }))
  } catch {
    return
  }
  const res = await resetPassword(row.id, value || undefined)
  ElMessage.success(res.data)
}

async function handleDelete(row) {
  try {
    await ElMessageBox.prompt(
      `删除后该用户的对话、上传文件、监测数据与分析记录将全部清除且不可恢复。请输入用户名「${row.username}」确认删除`,
      '删除用户',
      {
        confirmButtonText: '删除',
        cancelButtonText: '取消',
        type: 'warning',
        inputPlaceholder: row.username,
        inputValidator: (val) => val === row.username ? true : '用户名不匹配'
      }
    )
  } catch {
    return
  }
  await deleteUser(row.id)
  ElMessage.success('用户已删除')
  loadUsers()
}
</script>
