<template>
  <div class="page chat-page">
    <header class="chat-head">
      <el-page-header @back="goBack">
        <template #content>
          <span class="title">{{ peer.nickname ? `与 ${peer.nickname} 的对话` : '私信' }}</span>
        </template>
      </el-page-header>
      <router-link v-if="peerId" :to="`/users/${peerId}`" class="profile-link">
        查看主页 →
      </router-link>
    </header>

    <!-- 加载骨架 -->
    <div v-if="loading" class="card">
      <el-skeleton animated :rows="6" />
    </div>

    <!-- 加载失败（用户不存在等） -->
    <div v-else-if="loadError" class="card state-box">
      <p class="state-title">{{ errorText }}</p>
      <div class="state-actions">
        <button type="button" class="text-btn" @click="reload">重新加载 →</button>
        <button type="button" class="text-btn" @click="goBack">返回消息列表 →</button>
      </div>
    </div>

    <template v-else>
      <!-- 消息区 -->
      <section ref="scrollRef" class="card chat-body" aria-label="消息记录">
        <div v-if="messages.length === 0" class="chat-empty">
          <p class="hd-overline">No Messages</p>
          <p class="empty-text">
            {{ friend ? '还没有消息，发一条打个招呼吧' : '对方已不是你的好友，无法发送私信' }}
          </p>
        </div>
        <template v-else>
          <div v-if="hasMore" class="load-earlier">
            <button type="button" class="text-btn" :disabled="loadingMore" @click="loadEarlier">
              {{ loadingMore ? '加载中…' : '加载更早的消息' }}
            </button>
          </div>
          <div
            v-for="m in messages"
            :key="m.id"
            class="msg-row"
            :class="{ mine: isMine(m) }"
          >
            <div class="msg-bubble">{{ m.content }}</div>
            <time class="msg-time">{{ formatTime(m.createdAt) }}</time>
          </div>
        </template>
      </section>

      <!-- 输入区 -->
      <footer class="card composer">
        <template v-if="friend">
          <textarea
            v-model="draft"
            class="composer-input"
            rows="2"
            maxlength="500"
            placeholder="输入消息，回车发送，Shift+回车换行（最多 500 字）"
            @keydown.enter.exact="onInputEnter"
          ></textarea>
          <div class="composer-side">
            <span class="composer-count">{{ draft.length }}/500</span>
            <button type="button" class="ink-btn" :disabled="!canSend" @click="onSend">
              {{ sending ? '发送中…' : '发送' }}
            </button>
          </div>
        </template>
        <p v-else class="friend-tip">对方已不是你的好友，无法继续发送私信</p>
      </footer>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getConversation, sendMessage } from '../api/message'
import { useUserStore } from '../stores/user'
import { useNotificationStore } from '../stores/notification'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notification = useNotificationStore()

/** 每页消息条数（最新一页默认 30 条，与后端上限 50 对齐） */
const pageSize = 30
/** 轮询间隔（毫秒）：5 秒拉取一次最新一页 */
const POLL_INTERVAL = 5000

/** 对方用户 ID（取自路由参数） */
const peerId = computed(() => route.params.peerId)
/** 当前登录用户 ID */
const myId = computed(() => userStore.userInfo?.id)

/** 对方资料（昵称/头像） */
const peer = reactive({ nickname: '', avatar: '' })
/** 当前已加载的消息列表（按发送时间正序） */
const messages = ref([])
/** 会话消息总数（用于判断是否还有更早的消息） */
const total = ref(0)
/** 双方当前是否仍为好友（决定能否发送） */
const friend = ref(true)
/** 已加载到第几页（1=最新一页，越大越早） */
const loadedPage = ref(1)

/** 首屏加载中 */
const loading = ref(true)
/** 首屏加载失败 */
const loadError = ref(false)
/** 首屏失败提示文案 */
const errorText = ref('会话加载失败')
/** 加载更早消息中 */
const loadingMore = ref(false)
/** 发送请求进行中 */
const sending = ref(false)
/** 输入框草稿（发送失败时保留） */
const draft = ref('')
/** 消息滚动容器 */
const scrollRef = ref(null)

/** 是否还有更早的消息 */
const hasMore = computed(() => messages.value.length < total.value)
/** 是否可发送：非空草稿 + 非发送中 + 仍是好友 */
const canSend = computed(() => !!draft.value.trim() && !sending.value && friend.value)

/** 轮询重入保护与定时器句柄 */
let polling = false
let timer = null

/** 判断消息是否由当前用户发出 */
function isMine(m) {
  return String(m.senderId) === String(myId.value)
}

/** 格式化时间：yyyy-MM-dd HH:mm */
function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

/** 将消息列表滚动到底部 */
async function scrollToBottom() {
  await nextTick()
  const el = scrollRef.value
  if (el) el.scrollTop = el.scrollHeight
}

/** 用会话详情响应更新页面状态；replace=true 覆盖消息列表，false 按 id 去重合并新消息 */
function applyDetail(res, replace) {
  peer.nickname = res?.peerNickname || ''
  peer.avatar = res?.peerAvatar || ''
  friend.value = !!res?.friend
  total.value = Number(res?.total) || 0
  const incoming = res?.messages || []
  if (replace) {
    messages.value = incoming
    return
  }
  const seen = new Set(messages.value.map((m) => m.id))
  const fresh = incoming.filter((m) => !seen.has(m.id))
  if (fresh.length) {
    messages.value = [...messages.value, ...fresh]
  }
}

/** 首屏加载会话详情：先加载用户信息，再取最新一页消息 */
async function loadInitial() {
  loading.value = true
  loadError.value = false
  try {
    if (!userStore.userInfo) await userStore.fetchMe()
    const res = await getConversation(peerId.value, 1, pageSize)
    applyDetail(res, true)
    loadedPage.value = 1
    await scrollToBottom()
    notification.refresh()
  } catch (e) {
    loadError.value = true
    errorText.value = e?.code === 404 ? '用户不存在' : '会话加载失败'
  } finally {
    loading.value = false
  }
}

/** 失败重试：重置错误态后重新加载 */
function reload() {
  messages.value = []
  total.value = 0
  loadedPage.value = 1
  loadInitial()
}

/** 加载更早一页消息，并保持当前阅读位置不跳动 */
async function loadEarlier() {
  if (loadingMore.value || !hasMore.value) return
  loadingMore.value = true
  const el = scrollRef.value
  const prevHeight = el ? el.scrollHeight : 0
  const prevTop = el ? el.scrollTop : 0
  try {
    const nextPage = loadedPage.value + 1
    const res = await getConversation(peerId.value, nextPage, pageSize)
    const seen = new Set(messages.value.map((m) => m.id))
    const older = (res?.messages || []).filter((m) => !seen.has(m.id))
    if (older.length) {
      messages.value = [...older, ...messages.value]
      loadedPage.value = nextPage
    }
    total.value = Number(res?.total) || total.value
    friend.value = !!res?.friend
    await nextTick()
    if (el) el.scrollTop = el.scrollHeight - prevHeight + prevTop
  } catch {
    // 失败提示由请求拦截器统一给出，保留当前列表
  } finally {
    loadingMore.value = false
  }
}

/** 轮询最新一页：按 id 去重合并新消息；用户停留在底部附近时自动跟随滚动 */
async function pollLatest() {
  if (polling || loading.value || loadError.value) return
  polling = true
  try {
    const el = scrollRef.value
    const nearBottom = !el || el.scrollHeight - el.scrollTop - el.clientHeight < 120
    const before = messages.value.length
    const res = await getConversation(peerId.value, 1, pageSize)
    applyDetail(res, false)
    if (messages.value.length > before && nearBottom) {
      await scrollToBottom()
    }
    notification.refresh()
  } catch {
    // 轮询失败静默，等待下一轮
  } finally {
    polling = false
  }
}

/** 回车发送（Shift+回车换行；输入法组合态回车不触发发送） */
function onInputEnter(e) {
  if (e.isComposing) return
  e.preventDefault()
  onSend()
}

/** 发送私信：成功后追加消息并清空草稿，失败保留草稿 */
async function onSend() {
  if (!canSend.value) return
  const content = draft.value.trim()
  sending.value = true
  try {
    const msg = await sendMessage(peerId.value, content)
    if (msg && !messages.value.some((m) => m.id === msg.id)) {
      messages.value = [...messages.value, msg]
      total.value = Math.max(total.value + 1, messages.value.length)
    }
    draft.value = ''
    await scrollToBottom()
  } catch {
    // 失败保留草稿，错误提示由请求拦截器统一给出
  } finally {
    sending.value = false
  }
}

/** 返回上一页，无历史时回消息列表 */
function goBack() {
  if (window.history.length > 1) router.back()
  else router.push('/messages')
}

/** 切换会话对象（同一组件复用）时重置状态并重新加载 */
function resetState() {
  peer.nickname = ''
  peer.avatar = ''
  messages.value = []
  total.value = 0
  friend.value = true
  loadedPage.value = 1
  draft.value = ''
  loadError.value = false
}

watch(
  () => route.params.peerId,
  async (id, oldId) => {
    if (!id || id === oldId) return
    resetState()
    await loadInitial()
  }
)

onMounted(async () => {
  await loadInitial()
  timer = setInterval(pollLatest, POLL_INTERVAL)
})

onUnmounted(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})
</script>

<style scoped>
.page.chat-page {
  max-width: 880px;
  height: 100%;
  margin: 0 auto;
  padding: var(--hd-space-2) var(--hd-space-3);
  display: flex;
  flex-direction: column;
  gap: var(--hd-space-2);
}

/* ---- 页头 ---- */
.chat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--hd-space-2);
  padding-bottom: var(--hd-space-1);
  border-bottom: var(--hd-hairline);
  flex-shrink: 0;
}
.title {
  font-size: var(--hd-text-h3);
  font-weight: var(--hd-font-weight-medium);
}
.profile-link {
  flex-shrink: 0;
  color: var(--hd-primary-700);
  font-size: var(--hd-text-caption);
  letter-spacing: 0.08em;
  text-decoration: none;
}
.profile-link:hover {
  color: var(--hd-primary-600);
}

/* ---- 卡片 ---- */
.card {
  border: var(--hd-hairline);
  border-radius: var(--hd-radius-base);
  background: var(--hd-paper);
  padding: var(--hd-space-2);
}

/* ---- 消息区 ---- */
.chat-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: var(--hd-space-1);
}
.chat-empty {
  margin: auto;
  text-align: center;
  display: flex;
  flex-direction: column;
  gap: var(--hd-space-1);
}
.empty-text {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
}
.load-earlier {
  display: flex;
  justify-content: center;
  padding-bottom: var(--hd-space-1);
}
.text-btn {
  border: none;
  background: none;
  color: var(--hd-primary-700);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  letter-spacing: 0.08em;
  cursor: pointer;
}
.text-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.msg-row {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 3px;
  max-width: 100%;
}
.msg-row.mine {
  align-items: flex-end;
}
.msg-bubble {
  max-width: 72%;
  padding: 8px 12px;
  border-radius: var(--hd-radius-base);
  background: var(--hd-neutral-100);
  color: var(--hd-ink);
  font-size: var(--hd-text-body);
  line-height: var(--hd-text-body-line);
  white-space: pre-wrap;
  word-break: break-word;
}
.msg-row.mine .msg-bubble {
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
}
.msg-time {
  color: var(--hd-neutral-400);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  letter-spacing: 0.04em;
}

/* ---- 输入区 ---- */
.composer {
  flex-shrink: 0;
  display: flex;
  align-items: flex-end;
  gap: var(--hd-space-1);
}
.composer-input {
  flex: 1;
  min-height: 56px;
  max-height: 140px;
  padding: 8px 10px;
  border: var(--hd-hairline-strong);
  border-radius: var(--hd-radius-base);
  background: var(--hd-paper);
  color: var(--hd-ink);
  font-family: inherit;
  font-size: var(--hd-text-body);
  line-height: var(--hd-text-body-line);
  resize: none;
  outline: none;
  transition: border-color var(--hd-duration-fast) ease-out;
}
.composer-input:focus {
  border-color: var(--hd-primary-600);
}
.composer-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
  flex-shrink: 0;
}
.composer-count {
  color: var(--hd-neutral-400);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  font-variant-numeric: tabular-nums;
}
.ink-btn {
  padding: 8px 20px;
  border: 1px solid var(--hd-ink);
  border-radius: var(--hd-radius-base);
  background: var(--hd-ink);
  color: var(--hd-on-ink);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  letter-spacing: 0.12em;
  cursor: pointer;
  transition: background-color var(--hd-duration-fast), border-color var(--hd-duration-fast);
}
.ink-btn:hover:not(:disabled) {
  background: var(--hd-primary-700);
  border-color: var(--hd-primary-700);
}
.ink-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.friend-tip {
  width: 100%;
  text-align: center;
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
  padding: 6px 0;
}

/* ---- 状态页 ---- */
.state-box {
  padding: var(--hd-space-5) 0;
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
.state-actions {
  display: flex;
  gap: var(--hd-space-2);
  margin-top: var(--hd-space-1);
}

@media (max-width: 720px) {
  .page.chat-page {
    padding: var(--hd-space-2) var(--hd-space-2);
  }
  .msg-bubble {
    max-width: 86%;
  }
}
</style>
