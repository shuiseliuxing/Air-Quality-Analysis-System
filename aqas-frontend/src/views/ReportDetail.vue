<template>
  <div v-loading="loading">
    <el-page-header @back="$router.push('/reports')" title="返回">
      <template #content>{{ report?.title || '预警报告' }}</template>
      <template #extra>
        <div v-if="report && report.status === 'done'" class="no-print" style="display: flex; gap: 8px">
          <el-button size="small" @click="handleExportMarkdown">导出 Markdown</el-button>
          <el-button size="small" type="primary" plain @click="handlePrint">打印 / 导出 PDF</el-button>
        </div>
      </template>
    </el-page-header>

    <template v-if="report">
      <div class="meta-row">
        <el-tag :type="sourceType(report.triggerSource)" size="small">{{ sourceText(report.triggerSource) }}</el-tag>
        <el-tag :type="statusType(report.status)" size="small">{{ statusText(report.status) }}</el-tag>
        <el-tag v-if="report.reviewStatus === 'approved'" type="success" size="small" effect="plain">已通过专业复核</el-tag>
        <el-tag v-else-if="report.reviewStatus === 'flagged'" type="warning" size="small" effect="plain">专业复核提示</el-tag>
        <span class="meta-item">创建时间：{{ formatTime(report.createdAt) }}</span>
        <span v-if="report.tokensConsumed" class="meta-item">消耗 tokens：{{ report.tokensConsumed }}</span>
      </div>

      <el-alert v-if="report.reviewStatus === 'approved' && report.reviewNote" type="success" :closable="false" show-icon style="margin-top: 12px"
        title="专业复核说明" :description="report.reviewNote" />
      <el-alert v-else-if="report.reviewStatus === 'flagged'" type="warning" :closable="false" show-icon style="margin-top: 12px"
        title="专业复核提示（内容存在偏差，请参考审核员批注）" :description="report.reviewNote || '本报告由 AI 自动生成，审核员已标注存在潜在偏差，请谨慎参考。'" />

      <el-card v-if="report.status === 'generating'" style="margin-top: 16px">
        <el-skeleton :rows="8" animated />
        <div class="gen-tip">AI 正在融合当日监测数据、室外天气与您的健康画像生成报告，通常需要几十秒，完成后自动展示…</div>
      </el-card>

      <el-alert v-else-if="report.status === 'failed'" type="error" :closable="false" show-icon style="margin-top: 16px"
        :title="report.errorMessage || '报告生成失败'" description="可返回列表页重新手动生成。" />

      <el-card v-else style="margin-top: 16px">
        <div class="md-body" v-html="formatMarkdown(report.content)"></div>
      </el-card>

      <el-alert v-if="pollExhausted" type="info" :closable="false" show-icon style="margin-top: 12px"
        title="生成时间较长，已停止自动刷新，请稍后重新进入本页查看。" />
    </template>

    <el-empty v-if="!report && !loading" description="报告不存在或已删除" />
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { getReportDetail, markRead } from '../api/report'
import { formatMarkdown } from '../utils/markdown'
import { downloadMarkdown, printPageWithTitle } from '../utils/export'

const route = useRoute()
const report = ref(null)
const loading = ref(false)
const pollExhausted = ref(false)
let pollTimer = null
let pollCount = 0
let readMarked = false

function formatTime(t) { return t ? t.replace('T', ' ').slice(0, 19) : '' }
function sourceText(s) { return { manual: '手动', login: '登录', auto: '定时', subscribe: '订阅' }[s] || s }
function sourceType(s) { return { manual: 'primary', login: 'success', auto: 'warning', subscribe: 'success' }[s] || 'info' }
function reviewText(s) { return { pending: '待复核', approved: '已通过专业复核', flagged: '专业复核提示（存在偏差）' }[s] || '待复核' }

function handleExportMarkdown() {
  if (!report.value) return
  const r = report.value
  const lines = [
    `# ${r.title}`,
    '',
    `- 触发方式：${sourceText(r.triggerSource)}`,
    `- 生成时间：${formatTime(r.createdAt)}`,
    `- 复核状态：${reviewText(r.reviewStatus)}`
  ]
  if (r.reviewNote) {
    lines.push(`- 专业复核批注：${r.reviewNote}`)
  }
  lines.push('', '---', '', r.content || '')
  downloadMarkdown(r.title || `预警报告_${r.id}`, lines.join('\n'))
}

function handlePrint() {
  if (!report.value) return
  printPageWithTitle(report.value.title || `预警报告_${report.value.id}`)
}
function statusText(s) { return { generating: '生成中', done: '已完成', failed: '失败' }[s] || s }
function statusType(s) { return { generating: 'info', done: 'success', failed: 'danger' }[s] || 'info' }

function stopPolling() {
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
}

async function load(silent = false) {
  if (!silent) loading.value = true
  try {
    const res = await getReportDetail(route.params.id)
    report.value = res.data
    if (report.value.status === 'generating') {
      startPolling()
    } else {
      stopPolling()
      if (report.value.status === 'done') await tryMarkRead()
    }
  } catch {
    stopPolling()
    if (!silent) report.value = null
  } finally {
    if (!silent) loading.value = false
  }
}

function startPolling() {
  if (pollTimer) return
  pollCount = 0
  pollTimer = setInterval(async () => {
    if (++pollCount > 100) {
      stopPolling()
      pollExhausted.value = true
      return
    }
    await load(true)
  }, 3000)
}

async function tryMarkRead() {
  if (readMarked || !report.value || report.value.isRead) return
  readMarked = true
  try {
    await markRead(report.value.id)
    report.value.isRead = true
    window.dispatchEvent(new CustomEvent('aqas:report-refresh'))
  } catch { /* request.js 已统一提示 */ }
}

watch(() => route.params.id, (id, old) => {
  if (!id || id === old) return
  stopPolling()
  report.value = null
  readMarked = false
  pollExhausted.value = false
  load()
})

onMounted(() => { load() })
onUnmounted(() => { stopPolling() })
</script>

<style scoped>
.meta-row { margin-top: 14px; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.meta-item { font-size: 13px; color: #909399; }
.gen-tip { margin-top: 12px; font-size: 13px; color: #909399; text-align: center; }
</style>