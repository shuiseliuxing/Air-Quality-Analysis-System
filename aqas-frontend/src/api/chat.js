import request from './request'
import router from '../router'
import { getAuthItem, clearAuth } from '../utils/authStorage'

export function createSession(data) { return request.post('/chat/session', data || {}) }
export function getSessions() { return request.get('/chat/sessions') }
export function getMessages(sessionId) { return request.get(`/chat/messages/${sessionId}`) }
export function deleteSession(sessionId) { return request.delete(`/chat/session/${sessionId}`) }

/**
 * 流式发送对话消息：onDelta 收文本增量，onDone 收落库后的消息对象，onError 收错误文案。
 * 走原生 fetch 而非 axios，因为浏览器里 axios 无法增量读取响应体。
 */
export async function sendMessageStream(payload, { onDelta, onSources, onDone, onError, signal } = {}) {
  let response
  try {
    response = await fetch('/api/chat/message/stream', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Accept': 'text/event-stream',
        Authorization: `Bearer ${getAuthItem('token') || ''}`
      },
      body: JSON.stringify(payload),
      signal
    })
  } catch (e) {
    if (e.name !== 'AbortError') onError?.(e.message || '网络错误')
    return
  }

  // 流开始前的校验失败和安全拦截会返回普通 JSON，而不是事件流
  const contentType = response.headers.get('content-type') || ''
  if (!response.ok || contentType.includes('application/json')) {
    let body = {}
    try {
      body = await response.json()
    } catch {
      // 响应体不是合法 JSON，用 HTTP 状态码兜底
    }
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
    onDelta,
    onSources,
    onDone: message => { finished = true; onDone?.(message) },
    onError: message => { finished = true; onError?.(message) }
  }

  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      // stream: true 必须保留，否则跨网络包分割的多字节中文会解码成乱码
      buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')

      let separator
      while ((separator = buffer.indexOf('\n\n')) !== -1) {
        dispatchSseEvent(buffer.slice(0, separator), handlers)
        buffer = buffer.slice(separator + 2)
      }
      // 收到终止事件就自己断开：代理不会转发服务端的关闭，继续等 read() 永远不返回
      if (finished) break
    }
    if (!finished) {
      buffer += decoder.decode()
      if (buffer.trim()) dispatchSseEvent(buffer, handlers)
    }
  } catch (e) {
    // 收到 done/error 之后服务端关闭连接可能表现为读取异常，此时不算失败
    if (!finished && e.name !== 'AbortError') onError?.(e.message || '连接中断')
    return
  } finally {
    await reader.cancel().catch(() => {})
  }

  if (!finished && !signal?.aborted) onError?.('连接中断')
}

function dispatchSseEvent(raw, handlers) {
  let event = 'message'
  const dataLines = []

  for (const line of raw.split('\n')) {
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      const data = line.slice(5)
      dataLines.push(data.startsWith(' ') ? data.slice(1) : data)
    }
  }
  if (!dataLines.length) return

  let data
  try {
    data = JSON.parse(dataLines.join('\n'))
  } catch {
    return
  }

  if (event === 'delta') handlers.onDelta?.(data.content || '')
  else if (event === 'sources') handlers.onSources?.(Array.isArray(data.citations) ? data.citations : [])
  else if (event === 'done') handlers.onDone(data.message)
  else if (event === 'error') handlers.onError(data.message || 'AI 服务异常')
}
