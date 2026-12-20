<template>
  <el-card>
    <template #header>
      <div class="header-bar">
        <span>审核与操作日志</span>
        <div class="toolbar">
          <el-select v-model="filters.module" placeholder="全部模块" clearable style="width: 130px" @change="handleSearch">
            <el-option label="知识库" value="knowledge" />
            <el-option label="报告与分析" value="analysis" />
          </el-select>
          <el-select v-model="filters.action" placeholder="全部操作" clearable style="width: 155px" @change="handleSearch">
            <el-option v-for="(label, key) in ACTION_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
          <el-checkbox v-model="filters.onlyMine" @change="handleSearch">仅看我的操作</el-checkbox>
          <el-button type="primary" plain @click="handleSearch">刷新</el-button>
        </div>
      </div>
    </template>

    <el-table :data="list" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column label="操作时间" width="170">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作人" width="150">
        <template #default="{ row }">
          <span>{{ row.username }}</span>
          <el-tag v-if="row.userRole" size="small" :type="row.userRole === 'ADMIN' ? 'danger' : 'success'" style="margin-left: 6px">
            {{ row.userRole === 'ADMIN' ? '管理员' : row.userRole === 'REVIEWER' ? '审核员' : row.userRole }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="模块" width="110">
        <template #default="{ row }">
          <el-tag size="small" type="info">{{ MODULE_LABELS[row.module] || row.module }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作动作" width="135">
        <template #default="{ row }">
          <el-tag size="small" :type="actionTagType(row.action)">{{ ACTION_LABELS[row.action] || row.action }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="目标对象" width="145">
        <template #default="{ row }">
          {{ TARGET_LABELS[row.targetType] || row.targetType || '--' }}
          <span v-if="row.targetId" style="color: #909399"> #{{ row.targetId }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作详情" min-width="260" show-overflow-tooltip>
        <template #default="{ row }">{{ formatDetail(row.detail) }}</template>
      </el-table-column>
      <el-table-column prop="ipAddress" label="IP" width="130" />
    </el-table>

    <div class="pager">
      <el-pagination v-model:current-page="page" :page-size="15" :total="total" layout="total, prev, pager, next" @current-change="loadLogs" />
    </div>
  </el-card>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { getReviewLogs } from '../../api/review'

const MODULE_LABELS = {
  knowledge: '知识库',
  analysis: '报告与分析',
  admin: '系统管理',
  auth: '认证',
  system: '系统'
}

const ACTION_LABELS = {
  upload_knowledge: '上传文档',
  update_knowledge: '编辑文档',
  enable_knowledge: '上架文档',
  disable_knowledge: '下架文档',
  revectorize_knowledge: '重新解析',
  delete_knowledge: '删除文档',
  review_report: '复核预警报告',
  review_analysis: '复核分析记录'
}

const TARGET_LABELS = {
  knowledge_base: '知识文档',
  warning_report: '预警报告',
  analysis_record: '分析记录'
}

const REVIEW_STATUS_TEXT = {
  pending: '重置待复核',
  approved: '已核验无误',
  flagged: '标记存在偏差'
}

const list = ref([])
const loading = ref(false)
const page = ref(1)
const total = ref(0)
const filters = reactive({ module: '', action: '', onlyMine: false })

function formatTime(t) { return t ? t.replace('T', ' ').slice(0, 19) : '' }

function actionTagType(action) {
  if (action === 'delete_knowledge' || action === 'disable_knowledge') return 'danger'
  if (action === 'upload_knowledge' || action === 'enable_knowledge') return 'success'
  if (action === 'review_report' || action === 'review_analysis') return 'primary'
  return 'warning'
}

function formatDetail(detail) {
  if (!detail) return '--'
  if (typeof detail === 'string') return detail
  const parts = []
  if (detail.title) parts.push(`标题: ${detail.title}`)
  if (detail.category) parts.push(`分类: ${detail.category}`)
  if (detail.reviewStatus) parts.push(`结论: ${REVIEW_STATUS_TEXT[detail.reviewStatus] || detail.reviewStatus}`)
  if (detail.reviewNote) parts.push(`批注: ${detail.reviewNote}`)
  if (detail.overallAqi != null) parts.push(`综合AQI: ${detail.overallAqi}`)
  if (detail.enabled != null) parts.push(detail.enabled ? '已上架' : '已下架')
  return parts.length ? parts.join(' ｜ ') : JSON.stringify(detail)
}

async function loadLogs() {
  loading.value = true
  try {
    const res = await getReviewLogs({
      page: page.value,
      size: 15,
      module: filters.module || undefined,
      action: filters.action || undefined,
      onlyMine: filters.onlyMine
    })
    list.value = res.data.list || []
    total.value = res.data.total || 0
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  page.value = 1
  loadLogs()
}

onMounted(() => { loadLogs() })
</script>

<style scoped>
.header-bar { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px; }
.toolbar { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.pager { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>
