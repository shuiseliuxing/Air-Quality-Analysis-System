<template>
  <div class="chat-page">
    <div class="session-panel">
      <div class="session-header">
        <el-button type="primary" @click="handleNewSession" style="width: 100%">+ 新对话</el-button>
      </div>
      <div class="session-list">
        <div v-for="s in sessions" :key="s.id" :class="['session-item', { active: currentSession?.id === s.id }]" @click="selectSession(s)">
          <div class="session-title">{{ s.title }}</div>
          <div class="session-time">{{ formatTime(s.updatedAt) }}</div>
          <el-icon class="session-delete" @click.stop="handleDeleteSession(s.id)"><Delete /></el-icon>
        </div>
      </div>
    </div>

    <div class="chat-panel">
      <div v-if="!currentSession" class="empty-chat">
        <el-icon :size="64" color="#ddd"><ChatDotRound /></el-icon>
        <p>选择一个对话或创建新对话开始</p>
      </div>
      <template v-else>
        <div class="chat-header-bar">
          <div class="location-info">
            <el-icon><Location /></el-icon>
            <span v-if="userCity">{{ cityLabel(userCity) }}</span>
            <span v-else style="color: #999">未设置城市</span>
            <el-button link type="primary" size="small" @click="showCityDialog = true">
              {{ userCity ? '修改' : '设置' }}
            </el-button>
          </div>
        </div>
        <div class="message-list" ref="messageListRef">
          <div v-for="msg in messages" :key="msg.id" :class="['message', msg.role]">
            <div class="message-avatar">{{ msg.role === 'user' ? '我' : 'AI' }}</div>
            <div v-if="msg.role === 'user'" class="message-content user-text">{{ msg.content }}</div>
            <div v-else class="message-content">
              <div class="md-body" v-html="formatMarkdown(msg.content)"></div>
              <div v-if="msg.citations && msg.citations.length" class="citation-box">
                <button type="button" class="citation-toggle" @click="toggleCitations(msg.id)">
                  <el-icon><Document /></el-icon>
                  <span>参考知识库（{{ msg.citations.length }} 条片段：{{ citationTitleSummary(msg.citations) }}）</span>
                  <span class="citation-arrow">{{ expandedCitations[msg.id] ? '收起 ▲' : '展开 ▼' }}</span>
                </button>
                <div v-if="expandedCitations[msg.id]" class="citation-list">
                  <div v-for="(c, idx) in msg.citations" :key="idx" class="citation-item">
                    <div class="citation-item-head">
                      <span class="citation-doc">[{{ idx + 1 }}] 《{{ c.title || '知识库文档' }}》</span>
                      <el-tag v-if="c.score != null" size="small" type="success" effect="plain">
                        相关度 {{ (c.score * 100).toFixed(1) }}%
                      </el-tag>
                    </div>
                    <div v-if="c.snippet" class="citation-snippet">{{ c.snippet }}</div>
                  </div>
                </div>
              </div>
            </div>
          </div>
          <div v-if="sending && !streamStarted" class="message assistant">
            <div class="message-avatar">AI</div>
            <div class="message-content"><el-icon class="is-loading"><Loading /></el-icon> 思考中...</div>
          </div>
        </div>
        <div class="input-area">
          <div v-if="uploadedFiles.length" class="upload-tray">
            <div class="upload-summary">
              <el-icon><Document /></el-icon>
              <span>已上传 {{ uploadedFiles.length }}/{{ CHAT_MAX_FILES }} 个文件 · {{ formatSize(totalSize) }}/{{ formatSize(CHAT_MAX_TOTAL_SIZE) }} · {{ totalRows }}/{{ CHAT_MAX_TOTAL_ROWS }} 行</span>
            </div>
            <div class="upload-chips">
              <div v-for="f in uploadedFiles" :key="f.id" class="upload-chip">
                <el-icon class="chip-icon"><Document /></el-icon>
                <div class="chip-text">
                  <span class="chip-name" :title="f.originalName">{{ f.originalName }}</span>
                  <span class="chip-meta">{{ formatSize(f.fileSize) }} · {{ f.rowCount }} 行</span>
                </div>
                <el-icon class="chip-remove" @click="removeUploadedFile(f)"><Close /></el-icon>
              </div>
            </div>
          </div>
          <div class="input-actions">
            <el-tooltip :content="uploadHint" placement="top">
              <el-upload :show-file-list="false" :before-upload="handleFileUpload" accept=".xlsx,.xls,.csv">
                <el-button text><el-icon><Upload /></el-icon> 上传文件</el-button>
              </el-upload>
            </el-tooltip>
            <el-button text @click="goToDataAnalysis"><el-icon><DataAnalysis /></el-icon> 数据分析</el-button>
          </div>
          <div class="input-row">
            <el-input v-model="inputText" placeholder="输入消息... (Enter发送)" @keydown.enter.prevent="handleSend" :disabled="sending" size="large" />
            <el-button type="primary" @click="handleSend" :loading="sending" size="large" style="margin-left: 8px">发送</el-button>
          </div>
        </div>
      </template>
    </div>

    <CityDialog v-model="showCityDialog" :city="userCity" @saved="c => userCity = c" @located="c => userCity = c" />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onActivated, onBeforeUnmount, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, ChatDotRound, Loading, Upload, DataAnalysis, Location, Document, Close } from '@element-plus/icons-vue'
import { createSession, getSessions, sendMessageStream, getMessages, deleteSession } from '../api/chat'
import { uploadFile, parseFile, deleteFile } from '../api/file'
import { getUserCity } from '../api/auth'
import { cityLabel } from '../utils/city'
import { formatMarkdown } from '../utils/markdown'
import CityDialog from '../components/CityDialog.vue'
import { useUserStore } from '../stores/user'

const router = useRouter()
const userStore = useUserStore()
const sessions = ref([])
const currentSession = ref(null)
const inputText = ref('')
const messageListRef = ref(null)
const showCityDialog = ref(false)
const uploadedFiles = ref([])
const userCity = ref('')
const expandedCitations = reactive({})

function toggleCitations(msgId) {
  expandedCitations[msgId] = !expandedCitations[msgId]
}

function citationTitleSummary(citations) {
  const titles = [...new Set(citations.map(c => c.title || '知识库文档'))]
  const shown = titles.slice(0, 2).map(t => `《${t}》`).join('、')
  return titles.length > 2 ? `${shown} 等 ${titles.length} 篇` : shown
}

// 每会话独立消息/流状态：切会话不打断生成，旧会话的流在后台继续写自己的数组，
// 切回直接命中缓存（含 live 内容）；门面 computed 保留原名，模板零改动
const sessionStates = new Map()
function stateOf(id) {
  let st = sessionStates.get(id)
  if (!st) {
    st = reactive({ messages: [], sending: false, streamStarted: false, controller: null, loaded: false, loading: false })
    sessionStates.set(id, st)
  }
  return st
}
const currentState = computed(() => currentSession.value ? sessionStates.get(currentSession.value.id) : null)
const messages = computed(() => currentState.value?.messages ?? [])
const sending = computed(() => currentState.value?.sending ?? false)
const streamStarted = computed(() => currentState.value?.streamStarted ?? false)

// 对话仅用于小文件快速上传，按数量/总大小/总行数限额；大文件引导到数据分析页（该页支持 5MB 与大数据量预处理）
const CHAT_MAX_FILES = 5
const CHAT_MAX_TOTAL_SIZE = 5 * 1024 * 1024
const CHAT_MAX_TOTAL_ROWS = 2000
const uploadHint = `支持 xlsx / xls / csv；最多 ${CHAT_MAX_FILES} 个文件，总计 ≤ ${CHAT_MAX_TOTAL_SIZE / 1024 / 1024}MB 且 ≤ ${CHAT_MAX_TOTAL_ROWS} 行；大文件请前往「数据分析」页面`
const totalSize = computed(() => uploadedFiles.value.reduce((sum, f) => sum + (f.fileSize || 0), 0))
const totalRows = computed(() => uploadedFiles.value.reduce((sum, f) => sum + (f.rowCount || 0), 0))

// 记住当前会话（带 userId 防换账号后恢复他人会话），刷新/关闭后重进自动恢复，
// 后端断连时已落库的半截回复随历史消息一并呈现
const SESSION_KEY = 'aqas:chat:session'
watch(currentSession, s => {
  if (s) localStorage.setItem(SESSION_KEY, JSON.stringify({ userId: userStore.userId, sessionId: s.id }))
  else localStorage.removeItem(SESSION_KEY)
})

onMounted(async () => {
  await loadUserCity()
  await loadSessions()
  restoreLastSession()
})

// keep-alive 缓存期间城市可能在个人中心被改；离屏 DOM 会丢失滚动位置，切回恢复贴底
let activatedOnce = false
onActivated(() => {
  if (!activatedOnce) { activatedOnce = true; return }
  loadUserCity()
  scrollToBottom()
})

onBeforeUnmount(() => {
  for (const st of sessionStates.values()) st.controller?.abort()
})

async function restoreLastSession() {
  let saved
  try { saved = JSON.parse(localStorage.getItem(SESSION_KEY)) } catch { return }
  if (!saved || String(saved.userId) !== String(userStore.userId)) return
  const session = sessions.value.find(s => s.id === saved.sessionId)
  if (!session) return
  try {
    await selectSession(session)
  } catch {
    // 会话已删或无权限：回落空面板
    localStorage.removeItem(SESSION_KEY)
    currentSession.value = null
  }
}

async function loadUserCity() {
  try {
    const res = await getUserCity()
    if (res.data && res.data.city) {
      userCity.value = res.data.city
    }
  } catch (e) {
    console.warn('获取用户城市失败', e)
  }
}

async function loadSessions() {
  const res = await getSessions()
  sessions.value = res.data
}

async function handleNewSession() {
  const res = await createSession({ title: '新对话' })
  sessions.value.unshift(res.data)
  stateOf(res.data.id).loaded = true
  currentSession.value = res.data
}

async function selectSession(session) {
  currentSession.value = session
  const st = stateOf(session.id)
  // 缓存命中（含后台流正在写的内容）直接用；仅首次进入拉历史，loading 去重防连点重复拉取
  if (!st.loaded && !st.loading) {
    st.loading = true
    try {
      const res = await getMessages(session.id)
      // 拉取期间若已开流则不覆盖，避免吞掉 live 消息
      if (!st.sending) st.messages = res.data
      st.loaded = true
    } finally {
      st.loading = false
    }
  }
  scrollToBottom()
}

async function handleDeleteSession(id) {
  await ElMessageBox.confirm('确定删除此对话？', '提示', { type: 'warning' })
  const st = sessionStates.get(id)
  if (st) {
    // 会话都没了，续写无意义：中止并置空 controller，让旧流回调经 isStale 静默
    st.controller?.abort()
    st.controller = null
  }
  sessionStates.delete(id)
  await deleteSession(id)
  if (currentSession.value?.id === id) currentSession.value = null
  loadSessions()
}

async function handleSend() {
  if (!inputText.value.trim() || !currentSession.value) return
  const sessionId = currentSession.value.id
  const st = stateOf(sessionId)
  // 历史未加载完不允许发送，防止随后回填覆盖 live 消息
  if (st.sending || !st.loaded) return
  const text = inputText.value.trim()
  st.messages.push({ id: `u${Date.now()}`, role: 'user', content: text })
  inputText.value = ''
  st.sending = true
  st.streamStarted = false
  scrollToBottom()

  const controller = new AbortController()
  st.controller = controller
  // 必须是 reactive 对象，否则 push 进数组后继续修改它不会触发重渲染
  const assistantMsg = reactive({ id: `a${Date.now()}`, role: 'assistant', content: '', citations: [] })
  const isStale = () => st.controller !== controller
  const isCurrent = () => currentSession.value?.id === sessionId

  try {
    await sendMessageStream(
      { sessionId, content: text, city: userCity.value },
      {
        signal: controller.signal,
        onSources(citations) {
          if (isStale()) return
          assistantMsg.citations = citations
        },
        onDelta(chunk) {
          if (isStale()) return
          if (!st.streamStarted) {
            st.streamStarted = true
            st.messages.push(assistantMsg)
          }
          assistantMsg.content += chunk
          if (isCurrent()) scrollToBottom()
        },
        onDone(vo) {
          if (isStale()) return
          if (!st.streamStarted) {
            st.messages.push({ ...vo })
          } else {
            const wasExpanded = !!expandedCitations[assistantMsg.id]
            delete expandedCitations[assistantMsg.id]
            assistantMsg.id = vo.id
            assistantMsg.content = vo.content
            assistantMsg.citations = vo.citations || []
            if (wasExpanded) expandedCitations[vo.id] = true
          }
          if (isCurrent()) scrollToBottom()
          loadSessions()
        },
        onError(message) {
          if (isStale()) return
          if (!st.streamStarted) {
            st.messages.push({ id: `a${Date.now()}`, role: 'assistant', content: message || '发送失败，请重试' })
          } else if (isCurrent()) {
            ElMessage.error(message || 'AI 服务中断')
          }
          loadSessions()
        }
      }
    )
  } finally {
    // 只有这条流仍拥有该会话时才复位，避免踩掉删除/重发后新开的流
    if (st.controller === controller) {
      st.controller = null
      st.sending = false
      st.streamStarted = false
    }
  }
}

async function handleFileUpload(file) {
  if (uploadedFiles.value.length >= CHAT_MAX_FILES) {
    ElMessage.error(`最多上传 ${CHAT_MAX_FILES} 个文件，请先移除部分文件`)
    return false
  }
  if (totalSize.value + file.size > CHAT_MAX_TOTAL_SIZE) {
    ElMessage.error(`上传文件总大小不能超过 ${CHAT_MAX_TOTAL_SIZE / 1024 / 1024}MB，大文件请前往「数据分析」页面`)
    return false
  }
  try {
    const uploadRes = await uploadFile(file)
    const fileId = uploadRes.data.fileId
    ElMessage.info('文件上传成功，正在解析...')
    const parseRes = await parseFile(fileId)
    const rowCount = parseRes.data.rowCount ?? 0
    if (totalRows.value + rowCount > CHAT_MAX_TOTAL_ROWS) {
      // 行数超限：清掉刚上传的文件，引导用户去数据分析页处理大文件
      await deleteFile(fileId).catch(() => {})
      ElMessage.error(`数据总行数不能超过 ${CHAT_MAX_TOTAL_ROWS} 行，请前往「数据分析」页面分析大文件`)
      return false
    }
    uploadedFiles.value.push({
      id: fileId,
      originalName: uploadRes.data.originalName,
      fileSize: uploadRes.data.fileSize ?? file.size,
      rowCount
    })
    ElMessage.success('文件解析完成')
  } catch (e) {
    ElMessage.error('文件处理失败')
  }
  return false
}

async function removeUploadedFile(f) {
  try {
    await deleteFile(f.id)
    uploadedFiles.value = uploadedFiles.value.filter(x => x.id !== f.id)
    ElMessage.success('已移除文件')
  } catch {
    // 请求拦截器已弹出错误提示
  }
}

function formatSize(bytes) {
  if (bytes == null) return '--'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function goToDataAnalysis() {
  router.push('/data-analysis')
}

function scrollToBottom() {
  nextTick(() => {
    if (messageListRef.value) messageListRef.value.scrollTop = messageListRef.value.scrollHeight
  })
}

function formatTime(t) {
  if (!t) return ''
  return new Date(t).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })
}
</script>

<style scoped>
.chat-page { display: flex; height: calc(100vh - 120px); background: #fff; border-radius: 8px; overflow: hidden; }
.session-panel { width: 260px; border-right: 1px solid #e8e8e8; display: flex; flex-direction: column; }
.session-header { padding: 12px; border-bottom: 1px solid #e8e8e8; }
.session-list { flex: 1; overflow-y: auto; }
.session-item { padding: 12px 16px; cursor: pointer; border-bottom: 1px solid #f0f0f0; position: relative; }
.session-item:hover { background: #f5f7fa; }
.session-item.active { background: #ecf5ff; border-left: 3px solid #409eff; }
.session-title { font-size: 14px; color: #333; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.session-time { font-size: 12px; color: #999; margin-top: 4px; }
.session-delete { position: absolute; right: 12px; top: 50%; transform: translateY(-50%); color: #999; display: none; }
.session-item:hover .session-delete { display: block; }
.chat-panel { flex: 1; display: flex; flex-direction: column; }
.empty-chat { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; color: #999; }
.chat-header-bar { padding: 8px 16px; border-bottom: 1px solid #e8e8e8; background: #fafafa; }
.location-info { display: flex; align-items: center; gap: 6px; font-size: 14px; }
.location-info .el-icon { color: #409eff; }
.message-list { flex: 1; overflow-y: auto; padding: 20px; }
.message { display: flex; margin-bottom: 16px; gap: 12px; }
.message.user { flex-direction: row-reverse; }
.message-avatar { width: 36px; height: 36px; border-radius: 50%; background: #409eff; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 12px; flex-shrink: 0; }
.message.user .message-avatar { background: #67c23a; }
.message-content { max-width: 70%; padding: 12px 16px; border-radius: 12px; background: #f0f2f5; font-size: 14px; line-height: 1.6; word-break: break-word; }
.message.user .message-content { background: #ecf5ff; }
.message-content.user-text { white-space: pre-wrap; }
.citation-box { margin-top: 10px; padding-top: 8px; border-top: 1px dashed #d4dae3; }
.citation-toggle { display: inline-flex; align-items: center; gap: 6px; padding: 3px 10px; border: 1px solid #d9e6f7; border-radius: 14px; background: #fff; color: #3a6ea5; font-size: 12px; cursor: pointer; max-width: 100%; text-align: left; }
.citation-toggle:hover { background: #ecf5ff; border-color: #a0cfff; }
.citation-arrow { color: #909399; font-size: 11px; flex-shrink: 0; }
.citation-list { margin-top: 8px; display: flex; flex-direction: column; gap: 8px; }
.citation-item { padding: 8px 10px; background: #fff; border: 1px solid #e4e7ed; border-radius: 6px; font-size: 12px; }
.citation-item-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 4px; }
.citation-doc { font-weight: 600; color: #303133; }
.citation-snippet { color: #606266; line-height: 1.55; }
.input-area { border-top: 1px solid #e8e8e8; padding: 12px 16px; }
.upload-tray { margin-bottom: 10px; padding: 10px 12px; background: #f7f9fc; border: 1px solid #e8eef5; border-radius: 8px; }
.upload-summary { display: flex; align-items: center; gap: 6px; font-size: 12px; color: #6b7a90; margin-bottom: 8px; }
.upload-summary .el-icon { color: #409eff; }
.upload-chips { display: flex; flex-wrap: wrap; gap: 8px; }
.upload-chip { display: flex; align-items: center; gap: 8px; max-width: 240px; padding: 6px 10px; background: #fff; border: 1px solid #dce4ee; border-radius: 8px; transition: border-color .2s, box-shadow .2s; }
.upload-chip:hover { border-color: #409eff; box-shadow: 0 2px 8px rgba(64, 158, 255, .12); }
.chip-icon { color: #67c23a; font-size: 18px; flex-shrink: 0; }
.chip-text { display: flex; flex-direction: column; min-width: 0; }
.chip-name { font-size: 13px; color: #303133; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.chip-meta { font-size: 11px; color: #909399; }
.chip-remove { color: #c0c4cc; cursor: pointer; flex-shrink: 0; transition: color .2s; }
.chip-remove:hover { color: #f56c6c; }
.input-actions { margin-bottom: 8px; display: flex; gap: 8px; }
.input-row { display: flex; align-items: center; }
</style>
