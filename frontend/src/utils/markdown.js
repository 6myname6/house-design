import { marked } from 'marked'
import DOMPurify from 'dompurify'

// GFM + 换行即 <br>，与多数聊天产品的阅读习惯一致
marked.setOptions({ gfm: true, breaks: true })

/**
 * Marked 行内扩展：把知识库引用标记 [S1]…[Sn] 渲染为可点击按钮，
 * 供对话页点击后打开引用溯源抽屉并定位到对应出处。
 */
const citationRefExtension = {
  /** 扩展名称 */
  name: 'citationRef',
  /** 行内级别扩展 */
  level: 'inline',
  /**
   * 在剩余文本中定位下一个引用标记的起始位置，提升解析性能。
   *
   * @param {string} src 当前待解析的 Markdown 源文本
   * @returns {number|undefined} 引用标记起始下标；不存在时返回 undefined
   */
  start(src) {
    const match = /\[S\d+\]/.exec(src)
    return match ? match.index : undefined
  },
  /**
   * 匹配位于当前位置的引用标记并产出 token。
   *
   * @param {string} src 从当前位置开始的 Markdown 源文本
   * @returns {Object|undefined} 引用 token；不匹配时返回 undefined
   */
  tokenizer(src) {
    const match = /^\[S(\d+)\]/.exec(src)
    if (!match) return undefined
    return {
      type: 'citationRef',
      raw: match[0],
      /** 引用在 citations 数组中的下标（S1 → 0） */
      index: Math.max(0, Number(match[1]) - 1)
    }
  },
  /**
   * 把引用 token 渲染为带下标标记的按钮，交由 DOMPurify 继续消毒。
   *
   * @param {Object} token 引用 token
   * @returns {string} 渲染后的 HTML 片段
   */
  renderer(token) {
    return `<button type="button" class="citation-ref" data-citation-index="${token.index}">[S${token.index + 1}]</button>`
  }
}

marked.use({ extensions: [citationRefExtension] })

/**
 * 把 AI 返回的 Markdown 渲染为消毒后的安全 HTML。
 * AI 输出属于不可信内容，必须经 DOMPurify 过滤后才能 v-html，防止 XSS。
 */
export function renderMarkdown(text = '') {
  const rawHtml = marked.parse(text, { async: false })
  return DOMPurify.sanitize(rawHtml, { USE_PROFILES: { html: true } })
}
