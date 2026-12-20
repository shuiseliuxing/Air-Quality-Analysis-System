<template>
  <div>
    <el-card>
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center">
          <span>历史分析记录</span>
          <el-button type="danger" :disabled="!selectedIds.length" :loading="batchDeleting" @click="handleBatchDelete">
            批量删除{{ selectedIds.length ? `（${selectedIds.length}）` : '' }}
          </el-button>
        </div>
      </template>
      <el-table ref="tableRef" :data="records" v-loading="loading" stripe row-key="id" @selection-change="onSelectionChange">
        <el-table-column type="selection" width="45" :reserve-selection="true" />
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="sourceType" label="来源" width="100">
          <template #default="{ row }">
            <el-tag :type="row.sourceType === 'file' ? 'success' : 'primary'" size="small">{{ row.sourceType === 'file' ? '文件' : '对话' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="overallAqi" label="AQI" width="80">
          <template #default="{ row }">
            <span :style="{ color: getAqiColor(row.overallAqi), fontWeight: 'bold' }">{{ row.overallAqi }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="healthRiskLevel" label="风险等级" width="110">
          <template #default="{ row }">
            <el-tag :type="getRiskType(row.healthRiskLevel)" size="small">{{ getRiskText(row.healthRiskLevel) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="复核状态" width="120">
          <template #default="{ row }">
            <el-tooltip v-if="row.reviewNote" :content="row.reviewNote" placement="top">
              <el-tag :type="reviewTagType(row.reviewStatus)" size="small" effect="plain" style="cursor: help">
                {{ reviewTagText(row.reviewStatus) }}
              </el-tag>
            </el-tooltip>
            <el-tag v-else :type="reviewTagType(row.reviewStatus)" size="small" effect="plain">
              {{ reviewTagText(row.reviewStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="modelUsed" label="模型" width="120" />
        <el-table-column prop="responseTimeMs" label="响应时间" width="120">
          <template #default="{ row }">{{ row.responseTimeMs }}ms</template>
        </el-table-column>
        <el-table-column prop="createdAt" label="分析时间" width="180">
          <template #default="{ row }">{{ new Date(row.createdAt).toLocaleString('zh-CN') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button type="primary" link @click="$router.push(`/analysis/${row.id}`)">查看详情</el-button>
            <el-button type="danger" link :loading="deletingId === row.id" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 16px; display: flex; justify-content: flex-end">
        <el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="total, prev, pager, next" @current-change="loadRecords" />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getRecords, deleteRecord, deleteRecordsBatch } from '../api/analysis'

const records = ref([])
const loading = ref(false)
const page = ref(1)
const total = ref(0)
const deletingId = ref(null)
const tableRef = ref(null)
const selectedIds = ref([])
const batchDeleting = ref(false)

function reviewTagText(s) {
  return { approved: '已专业复核', flagged: '含复核提示', pending: '待复核' }[s] || '待复核'
}
function reviewTagType(s) {
  return { approved: 'success', flagged: 'warning', pending: 'info' }[s] || 'info'
}

onMounted(() => { loadRecords() })

async function loadRecords() {
  loading.value = true
  try {
    const res = await getRecords(page.value, 10)
    records.value = res.data.list
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm('确定删除这条分析记录？删除后不可恢复。', '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch {
    return // 用户取消
  }
  deletingId.value = row.id
  try {
    await deleteRecord(row.id)
    ElMessage.success('删除成功')
    // 当前页仅剩这一条且非首页时回退一页，避免刷新后停在空页
    if (records.value.length === 1 && page.value > 1) page.value -= 1
    await loadRecords()
  } catch {
    // 请求拦截器已弹出错误提示
  } finally {
    deletingId.value = null
  }
}

function onSelectionChange(rows) { selectedIds.value = rows.map(r => r.id) }

async function handleBatchDelete() {
  const ids = [...selectedIds.value]
  if (!ids.length) return
  try {
    await ElMessageBox.confirm(`确定删除选中的 ${ids.length} 条分析记录？删除后不可恢复。`, '批量删除确认', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消'
    })
  } catch { return }
  batchDeleting.value = true
  try {
    const res = await deleteRecordsBatch(ids)
    ElMessage.success(`已删除 ${res.data} 条记录`)
    tableRef.value?.clearSelection()
    if (ids.length >= records.value.length && page.value > 1) page.value -= 1
    await loadRecords()
  } catch { /* request.js 已统一提示 */ } finally { batchDeleting.value = false }
}

function getAqiColor(aqi) {
  if (aqi <= 50) return '#67c23a'
  if (aqi <= 100) return '#e6a23c'
  return '#f56c6c'
}

function getRiskType(level) {
  return { low: 'success', medium: 'warning', high: 'danger', very_high: 'danger' }[level] || 'info'
}

function getRiskText(level) {
  return { low: '低风险', medium: '中风险', high: '高风险', very_high: '极高风险' }[level] || level
}
</script>
