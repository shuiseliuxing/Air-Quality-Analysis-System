<template>
  <div>
    <el-card>
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center">
          <span>融合预警报告</span>
          <div style="display: flex; align-items: center; gap: 14px">
            <el-tooltip content="需先设置城市或今日有监测数据，才能开启订阅" placement="top" :disabled="eligible || subscribed">
              <span style="display: inline-flex; align-items: center; gap: 6px">
                <el-switch v-model="subscribed" :loading="subSaving"
                           :disabled="!subLoaded || subSaving || (!eligible && !subscribed)"
                           :before-change="beforeSubscriptionChange" />
                <span style="font-size: 13px; color: #606266">订阅报告</span>
              </span>
            </el-tooltip>
            <el-button type="primary" :loading="generating" @click="handleGenerate">
              <el-icon style="margin-right: 4px"><MagicStick /></el-icon>手动生成
            </el-button>
            <el-button type="danger" :disabled="!selectedIds.length" :loading="batchDeleting" @click="handleBatchDelete">
              批量删除{{ selectedIds.length ? `（${selectedIds.length}）` : '' }}
            </el-button>
          </div>
        </div>
      </template>
      <template v-if="subLoaded">
        <el-alert v-if="!eligible" type="warning" :closable="false" show-icon style="margin-bottom: 16px">
          <template #title>
            {{ subscribed ? '订阅已暂停生效：' : '' }}尚未设置城市且今日无监测数据，无法生成报告。
            <el-button link type="primary" size="small" @click="showCityDialog = true">设置城市</el-button>
          </template>
        </el-alert>
        <el-alert v-else-if="!subscribed" type="info" :closable="false" show-icon style="margin-bottom: 16px"
          title="订阅已关闭：登录与在线期间不再自动推送报告，您仍可点击「手动生成」随时生成。" />
        <el-alert v-else type="info" :closable="false" show-icon style="margin-bottom: 16px"
          title="报告综合当日监测数据、室外实时天气与您的健康画像由 AI 生成。手动生成限 10 分钟一次；订阅开启后立即生成首份报告，之后每日登录与在线期间约每小时自动推送（一小时内已有报告时自动顺延）。" />
      </template>
      <el-table ref="tableRef" :data="reports" v-loading="loading" stripe row-key="id" @row-click="openReport" @selection-change="onSelectionChange">
        <el-table-column type="selection" width="45" :reserve-selection="true" />
        <el-table-column prop="title" label="标题" min-width="240">
          <template #default="{ row }">
            <span v-if="!row.isRead && row.status === 'done'" class="unread-dot"></span>
            {{ row.title }}
            <el-tag v-if="row.reviewStatus === 'approved'" type="success" size="small" effect="plain" style="margin-left: 8px">已专业复核</el-tag>
            <el-tag v-else-if="row.reviewStatus === 'flagged'" type="warning" size="small" effect="plain" style="margin-left: 8px">含复核提示</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="触发方式" width="100">
          <template #default="{ row }">
            <el-tag :type="sourceType(row.triggerSource)" size="small">{{ sourceText(row.triggerSource) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="{ row }">
            <el-button type="primary" link @click.stop="$router.push(`/report/${row.id}`)">查看</el-button>
            <el-button type="danger" link :loading="deletingId === row.id" @click.stop="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 16px; display: flex; justify-content: flex-end">
        <el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="total, prev, pager, next" @current-change="loadReports" />
      </div>
    </el-card>
    <CityDialog v-model="showCityDialog" :city="city" @saved="handleCitySaved" @located="handleCitySaved" />
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MagicStick } from '@element-plus/icons-vue'
import { getReports, generateReport, deleteReport, deleteReportsBatch, getSubscription, setSubscription } from '../api/report'
import CityDialog from '../components/CityDialog.vue'

const router = useRouter()
const reports = ref([])
const loading = ref(false)
const generating = ref(false)
const page = ref(1)
const total = ref(0)
const deletingId = ref(null)
const tableRef = ref(null)
const selectedIds = ref([])
const batchDeleting = ref(false)
const subscribed = ref(false)
const eligible = ref(false)
const subLoaded = ref(false)
const subSaving = ref(false)
const city = ref('')
const showCityDialog = ref(false)
let pollTimer = null

function formatTime(t) { return t ? t.replace('T', ' ').slice(0, 19) : '' }
function sourceText(s) { return { manual: '手动', login: '登录', auto: '定时', subscribe: '订阅' }[s] || s }
function sourceType(s) { return { manual: 'primary', login: 'success', auto: 'warning', subscribe: 'success' }[s] || 'info' }
function statusText(s) { return { generating: '生成中', done: '已完成', failed: '失败' }[s] || s }
function statusType(s) { return { generating: 'info', done: 'success', failed: 'danger' }[s] || 'info' }

async function loadReports(silent = false) {
  if (!silent) loading.value = true
  try {
    const res = await getReports(page.value, 10)
    reports.value = res.data.list
    total.value = res.data.total
    syncPolling()
  } catch { /* request.js 已统一提示 */ } finally {
    if (!silent) loading.value = false
  }
}

// 有生成中的行才轮询，5s 静默刷新，全部落定即停
function syncPolling() {
  const hasGenerating = reports.value.some(r => r.status === 'generating')
  if (hasGenerating && !pollTimer) {
    pollTimer = setInterval(() => loadReports(true), 5000)
  } else if (!hasGenerating && pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function openReport(row, column) {
  if (column && column.type === 'selection') return
  router.push(`/report/${row.id}`)
}

async function loadSubscription() {
  try {
    const res = await getSubscription()
    const d = res.data || {}
    subscribed.value = !!d.subscribed
    eligible.value = !!d.eligible
    city.value = d.city || ''
    // 仅成功才渲染引导/放开开关，失败保持禁用避免误导
    subLoaded.value = true
  } catch { /* request.js 已统一提示 */ }
}

// before-change 返回 Promise<boolean>：失败不翻转，天然无回滚竞态
function beforeSubscriptionChange() {
  const next = !subscribed.value
  subSaving.value = true
  return setSubscription(next)
    .then((res) => {
      if (next) {
        const triggered = res.data && res.data.triggered
        ElMessage.success(triggered ? '已开启订阅，正在为您生成首份报告' : '已开启订阅，登录与在线期间将自动推送报告')
        if (triggered) loadReports()
      } else {
        ElMessage.success('已关闭订阅，不再自动推送')
      }
      return true
    })
    .catch(() => { loadSubscription(); return false })
    .finally(() => { subSaving.value = false })
}

// located 分支后端已落库，同样需要刷新资格
function handleCitySaved(c) {
  city.value = c
  loadSubscription()
}

async function handleGenerate() {
  generating.value = true
  try {
    const res = await generateReport()
    ElMessage.success('报告生成中，请稍候')
    router.push(`/report/${res.data.id}`)
  } catch { /* 429 限流/配额文案由 request.js 统一 toast */ } finally {
    generating.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm('确定删除这份预警报告？删除后不可恢复。', '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  deletingId.value = row.id
  try {
    await deleteReport(row.id)
    ElMessage.success('删除成功')
    if (reports.value.length === 1 && page.value > 1) page.value -= 1
    await loadReports()
  } catch { /* request.js 已统一提示 */ } finally {
    deletingId.value = null
  }
}

function onSelectionChange(rows) { selectedIds.value = rows.map(r => r.id) }

async function handleBatchDelete() {
  const ids = [...selectedIds.value]
  if (!ids.length) return
  try {
    await ElMessageBox.confirm(`确定删除选中的 ${ids.length} 份预警报告？删除后不可恢复。`, '批量删除确认', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消'
    })
  } catch { return }
  batchDeleting.value = true
  try {
    const res = await deleteReportsBatch(ids)
    ElMessage.success(`已删除 ${res.data} 份报告`)
    tableRef.value?.clearSelection()
    if (ids.length >= reports.value.length && page.value > 1) page.value -= 1
    await loadReports()
  } catch { /* request.js 已统一提示 */ } finally { batchDeleting.value = false }
}

onMounted(() => { loadReports(); loadSubscription() })
onUnmounted(() => { if (pollTimer) clearInterval(pollTimer) })
</script>

<style scoped>
.unread-dot { width: 6px; height: 6px; border-radius: 50%; background: #f56c6c; display: inline-block; margin-right: 6px; vertical-align: middle; }
</style>