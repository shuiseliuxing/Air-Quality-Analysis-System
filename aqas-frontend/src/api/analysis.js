import request from './request'
import router from '../router'
import { getAuthItem, clearAuth } from '../utils/authStorage'

export function analyze(data) { return request.post('/analysis/analyze', data) }
export function getRecords(page, size) { return request.get('/analysis/records', { params: { page, size } }) }
export function getRecordDetail(id) { return request.get(`/analysis/records/${id}`) }
export function deleteRecord(id) { return request.delete(`/analysis/records/${id}`) }
export function deleteRecordsBatch(ids) { return request.delete('/analysis/records/batch', { data: ids }) }

// SSE 流式分析，与 chat.js 的 sendMessageStream 同构（原生 fetch 才能边收边读响应体）。
// handlers：onDelta 文本增量 / onStage 阶段事件 / onDone 分析记录摘要 / onError 错误信息 / signal 中止
export async function analyzeStream(data, { onDelta, onStage, onDone, onError, signal } = {}) {
  let response
  try {
    response = await fetch('/api/analysis/analyze/stream', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Accept': 'text/event-stream',
        Authorization: `Bearer ${getAuthItem('token') || ''}`
      },
      body: JSON.stringify(data),
      signal
    })
  } catch (e) {
    if (e.name !== 'AbortError') onError?.(e.message || '网络错误')
    return
  }

  // 服务端在进入流式响应之前的校验错误会以 application/json 返回
  const contentType = response.headers.get('content-type') || ''
  if (!response.ok || contentType.includes('application/json')) {
    let body = {}
    try { body = await response.json() } catch { /* ignore */ }
    if (response.status === 401 || body.code === 401) {
      clearAuth()
      router.push('/login')
    }
    onError?.(body.message || `请求失败（HTTP ${response.status}）`)
    return
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let finished = false
  const handlers = {
    onStage,
    onDelta,
    onDone: record => { finished = true; onDone?.(record) },
    onError: message => { finished = true; onError?.(message) }
  }

  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')
      let separator
      while ((separator = buffer.indexOf('\n\n')) !== -1) {
        dispatchSseEvent(buffer.slice(0, separator), handlers)
        buffer = buffer.slice(separator + 2)
      }
      if (finished) break
    }
    if (!finished) {
      buffer += decoder.decode()
      if (buffer.trim()) dispatchSseEvent(buffer, handlers)
    }
  } catch (e) {
    if (!finished && e.name !== 'AbortError') onError?.(e.message || '连接中断')
    return
  } finally {
    await reader.cancel().catch(() => {})
  }

  if (!finished && !signal?.aborted) onError?.('连接中断')
}

function dispatchSseEvent(rawEvent, handlers) {
  let event = 'message'
  const dataLines = []
  for (const line of rawEvent.split('\n')) {
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      const data = line.slice(5)
      dataLines.push(data.startsWith(' ') ? data.slice(1) : data)
    }
  }
  if (dataLines.length === 0) return

  let data
  try { data = JSON.parse(dataLines.join('\n')) } catch { return }

  if (event === 'delta') handlers.onDelta?.(data.content || '')
  else if (event === 'stage') handlers.onStage?.(data)
  else if (event === 'done') handlers.onDone(data.record)
  else if (event === 'error') handlers.onError(data.message || 'AI 服务异常')
}
