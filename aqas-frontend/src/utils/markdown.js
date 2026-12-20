import { marked } from 'marked'
import DOMPurify from 'dompurify'

// breaks: 中文模型习惯单换行分段，不开启会被合并成一段
marked.setOptions({ gfm: true, breaks: true })

// AI 输出属于不可信 HTML，必须消毒后再 v-html；外链新窗口打开并阻断 opener
DOMPurify.addHook('afterSanitizeAttributes', (node) => {
  if (node.tagName === 'A') {
    node.setAttribute('target', '_blank')
    node.setAttribute('rel', 'noopener noreferrer')
  }
})

export function formatMarkdown(text) {
  if (!text) return ''
  return DOMPurify.sanitize(marked.parse(text))
}