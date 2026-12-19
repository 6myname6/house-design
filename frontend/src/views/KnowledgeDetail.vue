<template>
  <div class="page">
    <!-- 页头 -->
    <header class="page-head hd-rise">
      <div class="head-text">
        <p class="hd-overline">04 — Knowledge</p>
        <h2 class="head-title">{{ doc?.title || '文章详情' }}</h2>
        <p v-if="doc" class="head-meta">
          <span>{{ sourceLabel(doc.sourceType) }}</span>
          <span v-if="doc.fileName" class="mono ellipsis">{{ doc.fileName }}</span>
          <span>{{ doc.visibility === 'PRIVATE' ? '私有' : '公开' }}</span>
          <span class="mono">v{{ doc.version }}</span>
          <span class="mono">{{ doc.chunkCount }} 块</span>
          <time class="mono">{{ formatTime(doc.createdAt) }}</time>
        </p>
      </div>
      <button class="back-btn" type="button" @click="goBack">← 返回知识库</button>
    </header>

    <!-- 加载态 -->
    <div v-if="loading" class="state-box">
      <p class="hd-overline">Loading</p>
      <p class="state-desc">正在加载文章正文…</p>
    </div>

    <!-- 不存在或无权访问 -->
    <div v-else-if="notFound" class="state-box hd-rise">
      <p class="hd-overline">Not Found</p>
      <p class="state-title">文章不存在</p>
      <p class="state-desc">该文档可能已被删除，或属于他人的私有资料</p>
      <button class="ink-btn" type="button" @click="goBack">返回知识库</button>
    </div>

    <!-- 加载失败 -->
    <div v-else-if="loadError" class="state-box hd-rise">
      <p class="hd-overline">Error</p>
      <p class="state-title">文章加载失败</p>
      <button class="text-btn" type="button" @click="load">重新加载 →</button>
    </div>

    <!-- 内容主体 -->
    <template v-else-if="doc">
      <div class="doc-status">
        <span class="status" :class="statusClass(doc.status)">{{ statusText(doc.status) }}</span>
      </div>

      <p v-if="doc.status === 'FAILED' && doc.errorMessage" class="error-banner">{{ doc.errorMessage }}</p>

      <article v-if="doc.content" class="article hd-rise">
        <pre class="article-body">{{ doc.content }}</pre>
      </article>

      <div v-else class="state-box hd-rise">
        <p class="hd-overline">Pending</p>
        <p class="state-title">正文尚未就绪</p>
        <p class="state-desc">文档仍在入库处理中，解析完成后即可在此查看完整正文</p>
        <button class="text-btn" type="button" @click="load">刷新查看 →</button>
      </div>
    </template>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getKbDocumentContent } from '../api/kb'

const route = useRoute()
const router = useRouter()

/** 文档内容详情；null 表示尚未加载成功 */
const doc = ref(null)
/** 是否正在加载 */
const loading = ref(true)
/** 是否加载失败（非 404） */
const loadError = ref(false)
/** 文档不存在或无权访问 */
const notFound = ref(false)

onMounted(load)

/** 拉取文档正文详情：404 进入不存在态，其余错误进入可重试态 */
async function load() {
  loading.value = true
  loadError.value = false
  notFound.value = false
  try {
    doc.value = await getKbDocumentContent(route.params.id)
  } catch (e) {
    doc.value = null
    if (e?.code === 404) {
      notFound.value = true
    } else {
      loadError.value = true
    }
  } finally {
    loading.value = false
  }
}

/** 返回知识库列表页 */
function goBack() {
  router.push('/knowledge')
}

/** 状态文案 */
function statusText(status) {
  return {
    PENDING: '排队中',
    PARSING: '解析中',
    INDEXING: '向量化中',
    READY: '可检索',
    FAILED: '失败'
  }[status] || status
}

/** 状态样式类 */
function statusClass(status) {
  if (status === 'READY') return 'ok'
  if (status === 'FAILED') return 'fail'
  if (status === 'PENDING') return 'wait'
  return 'run'
}

/** 来源类型文案 */
function sourceLabel(type) {
  return { FILE: '文件', TEXT: '文本', URL: '链接' }[type] || type
}

/** ISO 时间格式化为 2026.11.10 */
function formatTime(t) {
  if (!t) return ''
  return String(t).slice(0, 10).replaceAll('-', '.')
}
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-4) var(--hd-space-4) var(--hd-space-6);
}

/* ---- 页头 ---- */
.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--hd-space-3);
  padding-bottom: var(--hd-space-3);
  border-bottom: var(--hd-hairline-strong);
}
.head-title {
  margin-top: 8px;
  font-size: 36px;
  line-height: 1.25;
  letter-spacing: 0.04em;
  word-break: break-word;
}
.head-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  margin-top: 10px;
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-overline);
  letter-spacing: 0.04em;
}
.head-meta > span:not(:first-child)::before,
.head-meta > time::before {
  content: '';
  display: inline-block;
  width: 1px;
  height: 9px;
  margin-right: 12px;
  background: var(--hd-neutral-300);
  vertical-align: middle;
}
.ellipsis {
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.back-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 0;
  border: none;
  background: none;
  color: var(--hd-ink);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  letter-spacing: 0.12em;
  cursor: pointer;
  white-space: nowrap;
  transition: color var(--hd-duration-fast);
}
.back-btn:hover { color: var(--hd-primary-700); }

/* ---- 状态与正文 ---- */
.doc-status {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--hd-space-2);
}
.status {
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  padding: 3px 8px;
  border: 1px solid currentColor;
  border-radius: var(--hd-radius-base);
}
.status.ok { color: var(--hd-success); }
.status.fail { color: var(--hd-danger); }
.status.run { color: var(--hd-primary-700); }
.status.wait { color: var(--hd-neutral-500); }

.error-banner {
  margin-top: var(--hd-space-2);
  padding: 10px 12px;
  border: 1px solid var(--hd-danger);
  border-radius: var(--hd-radius-base);
  color: var(--hd-danger);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  word-break: break-all;
}

.article {
  margin-top: var(--hd-space-3);
  padding: var(--hd-space-3);
  border: var(--hd-hairline);
  border-radius: var(--hd-radius-base);
  background: var(--hd-paper);
}
.article-body {
  margin: 0;
  color: var(--hd-ink);
  font-family: inherit;
  font-size: var(--hd-text-body);
  line-height: 1.9;
  white-space: pre-wrap;
  word-break: break-word;
}

/* ---- 状态页 ---- */
.mono { font-family: var(--hd-font-mono); }
.text-btn {
  border: none;
  background: none;
  color: var(--hd-primary-700);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  letter-spacing: 0.08em;
  cursor: pointer;
}
.text-btn:hover { color: var(--hd-primary-900); }

.ink-btn {
  padding: 10px 26px;
  border: 1px solid var(--hd-ink);
  border-radius: var(--hd-radius-base);
  background: var(--hd-ink);
  color: var(--hd-on-ink);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  letter-spacing: 0.14em;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color var(--hd-duration-fast), border-color var(--hd-duration-fast);
}
.ink-btn:hover {
  background: var(--hd-primary-700);
  border-color: var(--hd-primary-700);
}

.state-box {
  padding: var(--hd-space-6) 0;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--hd-space-1);
}
.state-title {
  font-family: var(--hd-font-display);
  font-size: var(--hd-text-h2);
  color: var(--hd-ink);
}
.state-desc {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
  max-width: 420px;
}
.state-box .ink-btn,
.state-box .text-btn { margin-top: var(--hd-space-2); }

/* ---- 窄屏 ---- */
@media (max-width: 720px) {
  .page { padding: var(--hd-space-3) var(--hd-space-2) var(--hd-space-5); }
  .page-head {
    flex-direction: column;
    align-items: flex-start;
  }
  .head-title { font-size: 28px; }
  .article { padding: var(--hd-space-2); }
  .ellipsis { max-width: 140px; }
}
</style>
