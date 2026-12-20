<template>
  <el-card>
    <template #header>
      <div class="header-bar">
        <span>知识库质检与管理</span>
        <div class="toolbar">
          <el-input v-model="keyword" placeholder="搜索文档标题" clearable style="width: 190px" @keyup.enter="handleFilter" @clear="handleFilter" />
          <el-select v-model="category" placeholder="全部分类" clearable style="width: 135px" @change="handleFilter">
            <el-option v-for="c in CATEGORIES" :key="c" :label="c" :value="c" />
          </el-select>
          <el-select v-model="statusFilter" placeholder="解析状态" clearable style="width: 120px" @change="handleFilter">
            <el-option label="待处理" :value="0" />
            <el-option label="已处理" :value="1" />
            <el-option label="处理失败" :value="2" />
          </el-select>
          <el-select v-model="enabledFilter" placeholder="上架状态" clearable style="width: 120px" @change="handleFilter">
            <el-option label="已上架" :value="true" />
            <el-option label="已下架" :value="false" />
          </el-select>
          <el-button @click="handleFilter">查询</el-button>
          <el-button type="success" plain @click="openSearchTest">RAG 召回测试</el-button>
          <el-button type="primary" @click="showUpload = true">上传文档</el-button>
        </div>
      </div>
    </template>

    <el-table :data="list" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
      <el-table-column prop="category" label="分类" width="120" />
      <el-table-column prop="fileType" label="类型" width="75">
        <template #default="{ row }"><el-tag size="small">{{ row.fileType }}</el-tag></template>
      </el-table-column>
      <el-table-column prop="chunkCount" label="分块数" width="80" />
      <el-table-column prop="status" label="解析状态" width="105">
        <template #default="{ row }">
          <el-tooltip v-if="row.status === 2 && row.errorMessage" :content="row.errorMessage" placement="top">
            <el-tag type="danger" size="small" style="cursor: help">处理失败</el-tag>
          </el-tooltip>
          <el-tag v-else :type="row.status === 0 ? 'info' : row.status === 1 ? 'success' : 'danger'" size="small">
            {{ { 0: '待处理', 1: '已处理', 2: '处理失败' }[row.status] }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="参与检索" width="100">
        <template #default="{ row }">
          <el-switch
            :model-value="row.enabled !== false"
            :loading="togglingId === row.id"
            inline-prompt
            active-text="上架"
            inactive-text="下架"
            @change="val => handleToggleEnabled(row, val)"
          />
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="创建时间" width="170">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="240" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === 1" type="primary" link size="small" @click="openChunks(row)">切片预览</el-button>
          <el-button type="primary" link size="small" @click="openEdit(row)">编辑</el-button>
          <el-button v-if="row.status === 2 || row.status === 1" type="warning" link size="small" :loading="revectorizing === row.id" @click="handleRevectorize(row)">重新解析</el-button>
          <el-button type="danger" link size="small" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div style="margin-top: 16px; display: flex; justify-content: flex-end">
      <el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="total, prev, pager, next" @current-change="loadList()" />
    </div>

    <!-- 上传文档弹窗 -->
    <el-dialog v-model="showUpload" title="上传知识文档" width="500px">
      <el-form :model="uploadForm" label-width="80px">
        <el-form-item label="标题" for="kb-title"><el-input id="kb-title" v-model="uploadForm.title" /></el-form-item>
        <el-form-item label="分类" for="kb-category">
          <el-select id="kb-category" v-model="uploadForm.category" style="width: 100%">
            <el-option v-for="c in CATEGORIES" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="文件" for="kb-file">
          <el-upload id="kb-file" ref="uploadRef" :auto-upload="false" :limit="1" accept=".pdf,.docx,.doc,.txt,.md" :on-change="onFileChange">
            <el-button>选择文件</el-button>
            <template #tip>
              <div class="el-upload__tip">支持 pdf / docx / doc / txt / md，单个文件不超过 5MB</div>
            </template>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showUpload = false">取消</el-button>
        <el-button type="primary" :loading="uploading" @click="handleUpload">上传</el-button>
      </template>
    </el-dialog>

    <!-- 编辑元信息弹窗 -->
    <el-dialog v-model="showEdit" title="编辑文档信息" width="460px">
      <el-form :model="editForm" label-width="70px">
        <el-form-item label="标题"><el-input v-model="editForm.title" /></el-form-item>
        <el-form-item label="分类">
          <el-select v-model="editForm.category" style="width: 100%">
            <el-option v-for="c in CATEGORIES" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showEdit = false">取消</el-button>
        <el-button type="primary" :loading="savingEdit" @click="handleSaveEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 切片预览抽屉 -->
    <el-drawer v-model="showChunks" :title="`切片质量预览 - ${currentDoc?.title || ''}`" size="640px">
      <div v-loading="chunksLoading">
        <div class="chunk-toolbar">
          <el-input v-model="chunkKeyword" placeholder="在切片中搜索关键词（如限值、甲醛、PM2.5）" clearable style="width: 320px" />
          <span class="chunk-summary">共 {{ filteredChunks.length }} / {{ chunks.length }} 个分块</span>
        </div>
        <el-empty v-if="!chunksLoading && !filteredChunks.length" description="暂无匹配切片" />
        <div v-for="(chunk, idx) in filteredChunks" :key="chunk.id" class="chunk-card">
          <div class="chunk-meta">
            <el-tag size="small" type="info">切片 #{{ (chunk.chunkIndex ?? idx) + 1 }}</el-tag>
            <span class="chunk-chars">{{ chunk.charCount }} 字符</span>
          </div>
          <pre class="chunk-content">{{ chunk.content }}</pre>
        </div>
      </div>
    </el-drawer>

    <!-- RAG 召回测试抽屉 -->
    <el-drawer v-model="showSearchTest" title="RAG 知识库召回测试（不计入用户统计）" size="680px">
      <el-form label-width="95px" @submit.prevent="runSearchTest">
        <el-form-item label="测试问题">
          <el-input
            v-model="searchForm.query"
            type="textarea"
            :rows="2"
            placeholder="例如：室内甲醛国家标准 GB/T 18883 限值是多少？"
            @keyup.ctrl.enter="runSearchTest"
          />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="返回条数">
              <el-input-number v-model="searchForm.topK" :min="1" :max="15" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="10">
            <el-form-item label="相似度阈值">
              <el-slider v-model="searchForm.threshold" :min="0" :max="1" :step="0.05" show-input :show-input-controls="false" />
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label-width="10px">
              <el-checkbox v-model="searchForm.includeDisabled">含已下架</el-checkbox>
            </el-form-item>
          </el-col>
        </el-row>
        <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px">
          <div class="sample-queries">
            <span style="font-size: 12px; color: #909399">示例：</span>
            <el-tag v-for="q in SAMPLE_QUERIES" :key="q" size="small" effect="plain" class="sample-tag" @click="pickSample(q)">{{ q }}</el-tag>
          </div>
          <el-button type="primary" :loading="searching" @click="runSearchTest">运行召回测试</el-button>
        </div>
      </el-form>

      <div v-if="searchResult" class="search-result-area">
        <div class="result-meta">
          命中 <strong>{{ searchResult.hits.length }}</strong> 条片段（耗时 {{ searchResult.elapsedMs }} ms，TopK={{ searchResult.topK }}，阈值={{ searchResult.threshold }}）
        </div>
        <el-empty v-if="!searchResult.hits.length" description="当前阈值下未命中任何片段，可尝试调低相似度阈值或补充知识库文档" />
        <div v-for="(hit, idx) in searchResult.hits" :key="idx" class="hit-card">
          <div class="hit-header">
            <div>
              <el-tag size="small" type="primary">#{{ idx + 1 }}</el-tag>
              <strong style="margin-left: 8px">{{ hit.title || '未命名文档' }}</strong>
              <el-tag v-if="hit.category" size="small" type="info" style="margin-left: 8px">{{ hit.category }}</el-tag>
              <el-tag v-if="hit.enabled === false" size="small" type="warning" style="margin-left: 6px">已下架</el-tag>
            </div>
            <el-tag size="small" :type="scoreTagType(hit.score)">
              相似度 {{ hit.score != null ? (hit.score * 100).toFixed(1) + '%' : 'N/A' }}
            </el-tag>
          </div>
          <pre class="chunk-content">{{ hit.content }}</pre>
        </div>
      </div>
    </el-drawer>
  </el-card>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getKnowledge,
  uploadKnowledge,
  updateKnowledge,
  toggleKnowledgeEnabled,
  getKnowledgeChunks,
  searchTestKnowledge,
  deleteKnowledge,
  revectorizeKnowledge
} from '../../api/admin'

const CATEGORIES = ['空气质量标准', '健康指南', '治理方法', '其他']
const SAMPLE_QUERIES = ['室内甲醛国标限值', 'PM2.5 24小时二级标准', '臭氧超标防护建议']

const route = useRoute()
const list = ref([])
const loading = ref(false)
const page = ref(1)
const total = ref(0)
const keyword = ref('')
const category = ref('')
const statusFilter = ref(null)
const enabledFilter = ref(null)

const showUpload = ref(false)
const uploading = ref(false)
const revectorizing = ref(null)
const togglingId = ref(null)
const uploadForm = reactive({ title: '', category: '其他', file: null })
const uploadRef = ref(null)
const MAX_FILE_SIZE = 5 * 1024 * 1024

const showEdit = ref(false)
const savingEdit = ref(false)
const editForm = reactive({ id: null, title: '', category: '其他' })

const showChunks = ref(false)
const chunksLoading = ref(false)
const currentDoc = ref(null)
const chunks = ref([])
const chunkKeyword = ref('')

const showSearchTest = ref(false)
const searching = ref(false)
const searchResult = ref(null)
const searchForm = reactive({ query: '', topK: 5, threshold: 0.4, includeDisabled: false })

let pollTimer = null

const filteredChunks = computed(() => {
  const kw = chunkKeyword.value.trim().toLowerCase()
  if (!kw) return chunks.value
  return chunks.value.filter(c => (c.content || '').toLowerCase().includes(kw))
})

function formatTime(t) {
  return t ? new Date(t).toLocaleString('zh-CN') : ''
}

function scoreTagType(score) {
  if (score == null) return 'info'
  if (score >= 0.7) return 'success'
  if (score >= 0.5) return 'warning'
  return 'danger'
}

onMounted(() => {
  loadList()
  if (route.query.searchTest === '1') {
    showSearchTest.value = true
  }
})
onUnmounted(() => { stopPolling() })

async function loadList(silent = false) {
  if (!silent) loading.value = true
  try {
    const params = {
      page: page.value,
      size: 10,
      category: category.value || undefined,
      keyword: keyword.value.trim() || undefined,
      status: statusFilter.value !== null && statusFilter.value !== '' ? statusFilter.value : undefined,
      enabled: enabledFilter.value !== null && enabledFilter.value !== '' ? enabledFilter.value : undefined
    }
    const res = await getKnowledge(params)
    list.value = res.data.list
    total.value = res.data.total
    syncPolling()
  } finally {
    if (!silent) loading.value = false
  }
}

function syncPolling() {
  const pending = list.value.some(item => item.status === 0)
  if (pending && !pollTimer) {
    pollTimer = setInterval(() => loadList(true), 3000)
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

function handleFilter() {
  page.value = 1
  loadList()
}

function onFileChange(file) {
  if (file.raw && file.raw.size > MAX_FILE_SIZE) {
    ElMessage.error(`文件不能超过 5MB（当前 ${(file.raw.size / 1024 / 1024).toFixed(1)}MB）`)
    uploadForm.file = null
    uploadRef.value?.clearFiles()
    return
  }
  uploadForm.file = file.raw
}

async function handleUpload() {
  if (!uploadForm.title || !uploadForm.file) {
    ElMessage.warning('请填写标题并选择文件')
    return
  }
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', uploadForm.file)
    formData.append('title', uploadForm.title)
    formData.append('category', uploadForm.category)
    await uploadKnowledge(formData)
    ElMessage.success('上传成功，正在后台解析文档')
    showUpload.value = false
    uploadForm.title = ''
    uploadForm.file = null
    uploadRef.value?.clearFiles()
    loadList()
  } finally {
    uploading.value = false
  }
}

function openEdit(row) {
  editForm.id = row.id
  editForm.title = row.title
  editForm.category = row.category || '其他'
  showEdit.value = true
}

async function handleSaveEdit() {
  if (!editForm.title.trim()) {
    ElMessage.warning('标题不能为空')
    return
  }
  savingEdit.value = true
  try {
    await updateKnowledge(editForm.id, { title: editForm.title.trim(), category: editForm.category })
    ElMessage.success('文档信息已更新')
    showEdit.value = false
    loadList(true)
  } finally {
    savingEdit.value = false
  }
}

async function handleToggleEnabled(row, enabled) {
  togglingId.value = row.id
  try {
    await toggleKnowledgeEnabled(row.id, enabled)
    row.enabled = enabled
    ElMessage.success(enabled ? '已上架，参与 RAG 检索' : '已下架，暂不参与检索')
  } finally {
    togglingId.value = null
  }
}

async function openChunks(row) {
  currentDoc.value = row
  chunkKeyword.value = ''
  chunks.value = []
  showChunks.value = true
  chunksLoading.value = true
  try {
    const res = await getKnowledgeChunks(row.id)
    chunks.value = res.data.chunks || []
  } finally {
    chunksLoading.value = false
  }
}

function openSearchTest() {
  showSearchTest.value = true
}

function pickSample(q) {
  searchForm.query = q
  runSearchTest()
}

async function runSearchTest() {
  if (!searchForm.query.trim()) {
    ElMessage.warning('请输入测试问题')
    return
  }
  searching.value = true
  try {
    const res = await searchTestKnowledge({
      query: searchForm.query.trim(),
      topK: searchForm.topK,
      threshold: searchForm.threshold,
      includeDisabled: searchForm.includeDisabled
    })
    searchResult.value = res.data
  } finally {
    searching.value = false
  }
}

async function handleRevectorize(row) {
  revectorizing.value = row.id
  try {
    await revectorizeKnowledge(row.id)
    ElMessage.success('已重新提交解析')
    await loadList(true)
  } finally {
    revectorizing.value = null
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确定删除文档"${row.title}"？`, '确认', { type: 'warning' })
  await deleteKnowledge(row.id)
  ElMessage.success('删除成功')
  loadList()
}
</script>

<style scoped>
.header-bar { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px; }
.toolbar { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.chunk-toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.chunk-summary { font-size: 13px; color: #909399; }
.chunk-card, .hit-card { border: 1px solid #ebeef5; border-radius: 8px; padding: 12px; margin-bottom: 12px; background: #fafafa; }
.chunk-meta, .hit-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.chunk-chars { font-size: 12px; color: #909399; }
.chunk-content { margin: 0; white-space: pre-wrap; word-break: break-word; font-family: inherit; font-size: 13px; line-height: 1.65; color: #303133; }
.sample-queries { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.sample-tag { cursor: pointer; }
.result-meta { font-size: 13px; color: #606266; margin-bottom: 12px; padding-bottom: 8px; border-bottom: 1px solid #ebeef5; }
</style>
