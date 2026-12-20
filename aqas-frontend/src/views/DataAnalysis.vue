<template>
  <div>
    <el-alert
      v-if="restoredRecord" type="warning" show-icon style="margin-bottom: 16px"
      :title="`上次分析已中断，已生成内容保存为记录 #${restoredRecord.id}`"
      @close="restoredRecord = null"
    >
      <el-button type="primary" link @click="router.push(`/analysis/${restoredRecord.id}`)">查看记录 →</el-button>
    </el-alert>
    <el-alert
      v-else-if="interruptedHint" type="info" show-icon style="margin-bottom: 16px"
      title="上次分析已中断，未找到保存的记录；若中断时已有生成内容，可稍后到历史记录查看，或重新发起分析"
      @close="interruptedHint = false"
    />
    <el-card>
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center">
          <span>数据文件</span>
          <div style="display: flex; gap: 16px; align-items: center">
            <span style="font-size: 13px; color: #909399">
              <el-icon style="vertical-align: -2px"><Location /></el-icon>
              {{ cityLabel(city) || '未设置城市' }}
              <template v-if="!city">（请在个人中心设置）</template>
            </span>
            <el-button plain @click="handleDownloadTemplate"><el-icon><Download /></el-icon>下载示例 CSV</el-button>
            <el-upload :show-file-list="false" :before-upload="handleBeforeUpload" accept=".xlsx,.xls,.csv">
              <el-button type="primary" :loading="uploading"><el-icon><Upload /></el-icon>上传数据文件</el-button>
            </el-upload>
          </div>
        </div>
      </template>

      <el-alert
        type="info" :closable="false" show-icon style="margin-bottom: 12px"
        title="支持 xlsx / xls / csv，单文件不超过 5MB。可识别列：PM2.5、PM10、SO2、NO2、CO、O3、甲醛、TVOC、温度、湿度、城市、采样时间（中英文列名均可），按文件实际含有的列动态分析"
      />

      <el-table :data="fileList" v-loading="loading" stripe @selection-change="rows => selectedFiles = rows">
        <el-table-column type="selection" width="45" :selectable="row => row.parseStatus === 'success' && row.rowCount > 0" />
        <el-table-column prop="originalName" label="文件名" min-width="180" show-overflow-tooltip />
        <el-table-column prop="fileType" label="类型" width="70">
          <template #default="{ row }"><el-tag size="small">{{ row.fileType }}</el-tag></template>
        </el-table-column>
        <el-table-column label="大小" width="90">
          <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
        </el-table-column>
        <el-table-column label="行数" width="80">
          <template #default="{ row }">{{ row.rowCount ?? '--' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tooltip v-if="row.parseStatus === 'failed' && row.errorMessage" :content="row.errorMessage" placement="top">
              <el-tag type="danger" size="small" style="cursor: help">解析失败</el-tag>
            </el-tooltip>
            <el-tag v-else :type="statusTag[row.parseStatus]?.type || 'info'" size="small">
              {{ statusTag[row.parseStatus]?.label || row.parseStatus }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="170">
          <template #default="{ row }">{{ new Date(row.createdAt).toLocaleString('zh-CN') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="{ row }">
            <el-button
              v-if="row.parseStatus === 'pending' || row.parseStatus === 'failed'"
              type="primary" link size="small" :loading="reparsing === row.id" @click="handleReparse(row)"
            >解析</el-button>
            <el-button type="danger" link size="small" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div style="margin-top: 12px">
        <el-input
          v-model="userNote"
          type="textarea"
          :autosize="{ minRows: 2, maxRows: 4 }"
          maxlength="500"
          show-word-limit
          :disabled="analyzing"
          placeholder="补充说明（可选）：告诉 AI 这批数据的背景或关注点，例如“数据来自新装修的卧室，重点分析甲醛和 TVOC，并给出入住建议”"
        />
      </div>

      <div style="margin-top: 12px; display: flex; justify-content: space-between; align-items: center">
        <span style="font-size: 13px; color: #909399">已选 {{ selectedFiles.length }} 个文件（仅解析成功且有数据的文件可选）</span>
        <el-button type="primary" :disabled="!selectedFiles.length || analyzing" @click="handleAnalyze">
          {{ analyzing ? '分析中...' : '开始分析' }}
        </el-button>
      </div>
    </el-card>

    <el-card v-if="analyzing || streamText || result" style="margin-top: 20px">
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center">
          <span>分析结果</span>
          <el-button v-if="analyzing" type="danger" plain size="small" @click="handleStop">停止</el-button>
        </div>
      </template>

      <el-alert
        v-if="promptStage" type="success" :closable="false" show-icon style="margin-bottom: 12px"
        :title="`共 ${promptStage.rowCount} 行数据，采用${promptStage.mode === 'raw' ? '原始数据直传' : '预处理统计'}模式`"
      />
      <el-alert v-if="generatingSuggestions" type="info" :closable="false" show-icon style="margin-bottom: 12px" title="正在生成改善建议..." />

      <div ref="streamBoxRef" class="stream-box">
        <div v-if="analyzing && !streamText" style="color: #909399"><el-icon class="is-loading"><Loading /></el-icon> 正在请求 AI 分析...</div>
        <div class="analysis-text md-body" v-html="formatMarkdown(streamText)"></div>
      </div>

      <template v-if="result">
        <el-row :gutter="20" style="margin-top: 16px">
          <el-col :span="8">
            <el-card shadow="hover">
              <div class="stat-card">
                <div class="stat-label">综合AQI</div>
                <div class="stat-value" :style="{ color: getAqiColor(result.overallAqi) }">{{ result.overallAqi }}</div>
                <div class="stat-desc">{{ result.healthRiskLevel || getAqiLevel(result.overallAqi) }}</div>
              </div>
            </el-card>
          </el-col>
          <el-col :span="8">
            <el-card shadow="hover">
              <div class="stat-card">
                <div class="stat-label">室内AQI</div>
                <div class="stat-value" :style="{ color: getAqiColor(result.indoorAqi) }">{{ result.indoorAqi }}</div>
                <div class="stat-desc">{{ getAqiLevel(result.indoorAqi) }}</div>
              </div>
            </el-card>
          </el-col>
          <el-col :span="8">
            <el-card shadow="hover">
              <div class="stat-card">
                <div class="stat-label">室外AQI</div>
                <div class="stat-value" :style="{ color: getAqiColor(result.outdoorAqi) }">{{ result.outdoorAqi }}</div>
                <div class="stat-desc">{{ result.weather?.description || getAqiLevel(result.outdoorAqi) }}</div>
              </div>
            </el-card>
          </el-col>
        </el-row>

        <el-row :gutter="20" style="margin-top: 16px">
          <el-col :span="14">
            <el-card v-if="result.weather" shadow="never">
              <template #header><span>室外天气 ({{ result.weather.city }})</span></template>
              <el-descriptions :column="2" border size="small">
                <el-descriptions-item label="温度">{{ result.weather.temperature }}°C</el-descriptions-item>
                <el-descriptions-item label="湿度">{{ result.weather.humidity }}%</el-descriptions-item>
                <el-descriptions-item label="风速">{{ result.weather.windSpeed }} m/s</el-descriptions-item>
                <el-descriptions-item label="PM2.5">{{ result.weather.pm25 }} μg/m³</el-descriptions-item>
                <el-descriptions-item label="PM10">{{ result.weather.pm10 }} μg/m³</el-descriptions-item>
                <el-descriptions-item label="耗时">{{ (result.responseTimeMs / 1000).toFixed(1) }}s</el-descriptions-item>
              </el-descriptions>
            </el-card>
          </el-col>
          <el-col :span="10">
            <el-card shadow="never">
              <template #header><span>改善建议</span></template>
              <div v-for="(s, i) in result.suggestions" :key="i" class="suggestion-item">
                <el-icon color="#409eff"><InfoFilled /></el-icon>
                <span>{{ s }}</span>
              </div>
              <el-empty v-if="!result.suggestions?.length" description="暂无建议" :image-size="60" />
            </el-card>
          </el-col>
        </el-row>

        <div style="margin-top: 16px; text-align: right">
          <el-button type="primary" link @click="router.push(`/analysis/${result.recordId}`)">查看完整报告 →</el-button>
        </div>
      </template>
    </el-card>

    <CityDialog v-model="showCityDialog" :city="city" @saved="handleCitySaved" @located="c => city = c" />
  </div>
</template>

<script setup>
import { ref, onMounted, onActivated, onDeactivated, onUnmounted, nextTick, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Upload, Download, Location, Loading, InfoFilled } from '@element-plus/icons-vue'
import { uploadFile, parseFile, getFiles, deleteFile } from '../api/file'
import { analyzeStream, getRecords } from '../api/analysis'
import { getUserCity } from '../api/auth'
import { formatMarkdown } from '../utils/markdown'
import { downloadSampleAirQualityCsv } from '../utils/export'
import { cityLabel } from '../utils/city'
import CityDialog from '../components/CityDialog.vue'
import { useUserStore } from '../stores/user'

// 与后端 system_config 的 upload.maxSize 默认值保持一致
const MAX_FILE_SIZE = 5 * 1024 * 1024
// 与后端 system_config 的 analysis.max-total-rows 默认值保持一致
const MAX_ANALYZE_ROWS = 50000

const router = useRouter()
const userStore = useUserStore()
const fileList = ref([])
const loading = ref(false)
const uploading = ref(false)
const reparsing = ref(null)
const selectedFiles = ref([])
const city = ref('')
const userNote = ref('')

const analyzing = ref(false)
const streamText = ref('')
const promptStage = ref(null)
const generatingSuggestions = ref(false)
const result = ref(null)
const streamBoxRef = ref(null)
const showCityDialog = ref(false)
const restoredRecord = ref(null)
const interruptedHint = ref(false)

function handleDownloadTemplate() {
  downloadSampleAirQualityCsv()
  ElMessage.success('已下载示例数据文件，可直接上传体验分析')
}
let abortController = null
let pollTimer = null
let pendingAnalyze = false

// 进行中标记（带 userId 防跨账号）：刷新/关闭会掐断流式分析，后端把已生成部分落库，
// 重进时按开始时间找回记录给出指引；正常完成即清除
const PENDING_KEY = 'aqas:analysis:pending'

// 对话框关闭即放弃本次“设置后自动分析”，避免残留标记误触发后续分析
watch(showCityDialog, v => { if (!v) pendingAnalyze = false })

const statusTag = {
  pending: { type: 'info', label: '待解析' },
  parsing: { type: 'warning', label: '解析中' },
  success: { type: 'success', label: '已解析' },
  failed: { type: 'danger', label: '解析失败' }
}

onMounted(() => {
  loadFiles()
  loadCity()
  restoreInterrupted()
})
// keep-alive 缓存期间文件可能在对话页被上传/删除、城市可能被改，切回时静默刷新；
// 离屏 DOM 会丢失滚动位置，离开时保存、切回恢复；解析轮询离屏暂停，避免后台空转
let activatedOnce = false
let savedScrollTop = 0
onActivated(() => {
  if (!activatedOnce) { activatedOnce = true; return }
  loadFiles(true)
  loadCity()
  nextTick(() => { if (streamBoxRef.value) streamBoxRef.value.scrollTop = savedScrollTop })
})
onDeactivated(() => {
  stopPolling()
  savedScrollTop = streamBoxRef.value?.scrollTop ?? 0
})
onUnmounted(() => {
  stopPolling()
  abortController?.abort()
})

async function restoreInterrupted() {
  let marker
  try { marker = JSON.parse(localStorage.getItem(PENDING_KEY)) } catch { return }
  if (!marker || String(marker.userId) !== String(userStore.userId)) return
  localStorage.removeItem(PENDING_KEY)
  try {
    const res = await getRecords(1, 5)
    const record = (res.data.list || []).find(r =>
      r.sourceType === 'file' && Date.parse(r.createdAt) > marker.startedAt)
    if (record) restoredRecord.value = record
    else interruptedHint.value = true
  } catch { /* request.js 已统一提示 */ }
}

async function loadCity() {
  try {
    const res = await getUserCity()
    city.value = res.data?.city || ''
  } catch (e) {
    console.warn('获取用户城市失败', e)
  }
}

async function loadFiles(silent = false) {
  if (!silent) loading.value = true
  try {
    const res = await getFiles()
    fileList.value = res.data || []
    syncPolling()
  } finally {
    if (!silent) loading.value = false
  }
}

// 解析在服务端是同步的，但若请求超时中断，状态可能停留在 pending/parsing，轮询兜底刷新
function syncPolling() {
  const pending = fileList.value.some(f => f.parseStatus === 'pending' || f.parseStatus === 'parsing')
  if (pending && !pollTimer) {
    pollTimer = setInterval(() => loadFiles(true), 3000)
  } else if (!pending) {
    stopPolling()
  }
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function formatSize(bytes) {
  if (bytes == null) return '--'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function handleBeforeUpload(file) {
  doUpload(file)
  return false // 手动 axios 上传，阻止 el-upload 自动 POST
}

async function doUpload(file) {
  if (file.size > MAX_FILE_SIZE) {
    ElMessage.error('文件大小不能超过 5MB')
    return
  }
  uploading.value = true
  try {
    const res = await uploadFile(file)
    const fileId = res.data.fileId
    await loadFiles(true)
    try {
      await parseFile(fileId)
      ElMessage.success(`"${file.name}" 解析完成`)
    } catch {
      ElMessage.warning(`"${file.name}" 已上传，解析仍在后台进行或失败，请关注状态列`)
    }
    await loadFiles(true)
  } finally {
    uploading.value = false
  }
}

async function handleReparse(row) {
  reparsing.value = row.id
  try {
    await parseFile(row.id)
    ElMessage.success('解析完成')
  } catch {
    // 解析失败或超时由状态列和轮询兜底展示
  } finally {
    reparsing.value = null
    loadFiles(true)
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确定删除"${row.originalName}"？对应的监测数据将一并删除`, '确认', { type: 'warning' })
  await deleteFile(row.id)
  ElMessage.success('删除成功')
  loadFiles()
}

async function handleAnalyze() {
  if (!city.value) {
    try {
      await ElMessageBox.confirm(
        '尚未设置城市，设置后可获取当地室外天气与污染物数据，用于室内外对比分析。是否现在设置？',
        '未设置城市',
        {
          confirmButtonText: '快捷设置',
          cancelButtonText: '不设城市继续分析',
          distinguishCancelAndClose: true,
          type: 'warning'
        }
      )
      pendingAnalyze = true
      showCityDialog.value = true
    } catch (action) {
      if (action === 'cancel') doAnalyze()
    }
    return
  }
  doAnalyze()
}

function handleCitySaved(c) {
  city.value = c
  if (pendingAnalyze) {
    pendingAnalyze = false
    doAnalyze()
  }
}

async function doAnalyze() {
  const totalRows = selectedFiles.value.reduce((sum, f) => sum + (f.rowCount || 0), 0)
  if (totalRows > MAX_ANALYZE_ROWS) {
    ElMessage.error(`所选数据共 ${totalRows} 行，超过单次分析上限 ${MAX_ANALYZE_ROWS} 行，请减少文件后重试`)
    return
  }
  analyzing.value = true
  localStorage.setItem(PENDING_KEY, JSON.stringify({ userId: userStore.userId, startedAt: Date.now() }))
  streamText.value = ''
  promptStage.value = null
  generatingSuggestions.value = false
  result.value = null
  abortController = new AbortController()
  await analyzeStream(
    { fileIds: selectedFiles.value.map(f => f.id), city: city.value || undefined, userNote: userNote.value.trim() || undefined },
    {
      signal: abortController.signal,
      onStage(stage) {
        if (stage.stage === 'prompt') promptStage.value = stage
        else if (stage.stage === 'suggestions') generatingSuggestions.value = true
      },
      onDelta(content) {
        streamText.value += content
        scrollToBottom()
      },
      onDone(record) {
        localStorage.removeItem(PENDING_KEY)
        result.value = record
        generatingSuggestions.value = false
        ElMessage.success('分析完成')
      },
      onError(message) {
        generatingSuggestions.value = false
        ElMessage.error(message)
      }
    }
  )
  analyzing.value = false
}

function handleStop() {
  abortController?.abort()
  analyzing.value = false
  ElMessage.info('已停止，已生成的部分分析会保存为记录')
}

async function scrollToBottom() {
  await nextTick()
  const box = streamBoxRef.value
  if (box) box.scrollTop = box.scrollHeight
}

function getAqiColor(aqi) {
  if (aqi <= 50) return '#67c23a'
  if (aqi <= 100) return '#e6a23c'
  if (aqi <= 150) return '#f56c6c'
  return '#c45656'
}

function getAqiLevel(aqi) {
  if (aqi <= 50) return '优'
  if (aqi <= 100) return '良'
  if (aqi <= 150) return '轻度污染'
  if (aqi <= 200) return '中度污染'
  return '重度污染'
}
</script>

<style scoped>
.stream-box { max-height: 420px; overflow-y: auto; padding: 4px; }
.analysis-text { font-size: 14px; line-height: 1.8; color: #333; }
.stat-card { text-align: center; padding: 10px 0; }
.stat-label { font-size: 14px; color: #999; }
.stat-value { font-size: 36px; font-weight: bold; margin: 8px 0; }
.stat-desc { font-size: 13px; color: #666; }
.suggestion-item { display: flex; align-items: flex-start; gap: 8px; margin-bottom: 12px; font-size: 14px; line-height: 1.6; }
</style>
