<template>
  <div class="page">
    <header class="page-head hd-rise">
      <div class="head-text">
        <p class="hd-overline">05 — Messages</p>
        <h2 class="head-title">消息</h2>
      </div>
    </header>

    <!-- 页签：会话 / 好友 / 关注通知 -->
    <div class="tabs" role="tablist">
      <button
        type="button"
        class="tab-btn"
        :class="{ active: activeTab === 'conversations' }"
        role="tab"
        :aria-selected="activeTab === 'conversations'"
        @click="switchTab('conversations')"
      >
        会话
        <span v-if="notification.messageUnread > 0" class="tab-count">
          {{ badgeText(notification.messageUnread) }}
        </span>
      </button>
      <button
        type="button"
        class="tab-btn"
        :class="{ active: activeTab === 'friends' }"
        role="tab"
        :aria-selected="activeTab === 'friends'"
        @click="switchTab('friends')"
      >
        好友
      </button>
      <button
        type="button"
        class="tab-btn"
        :class="{ active: activeTab === 'follows' }"
        role="tab"
        :aria-selected="activeTab === 'follows'"
        @click="switchTab('follows')"
      >
        关注通知
        <span v-if="notification.followUnread > 0" class="tab-count">
          {{ badgeText(notification.followUnread) }}
        </span>
      </button>
    </div>

    <!-- 会话列表 -->
    <template v-if="activeTab === 'conversations'">
      <div v-if="conversations.loading" class="card">
        <el-skeleton animated :rows="5" />
      </div>
      <div v-else-if="conversations.error" class="card state-box">
        <p class="state-title">会话加载失败</p>
        <button type="button" class="text-btn" @click="loadConversations(1)">重新加载 →</button>
      </div>
      <div v-else-if="conversations.records.length === 0" class="card state-box">
        <p class="hd-overline">Empty</p>
        <p class="state-title">还没有私信会话</p>
        <p class="state-desc">和好友互相关注后，就可以在主页发私信</p>
        <button type="button" class="text-btn" @click="switchTab('friends')">查看好友 →</button>
      </div>
      <template v-else>
        <ul class="entry-list card">
          <li
            v-for="c in conversations.records"
            :key="c.conversationId"
            class="entry-item"
            role="link"
            tabindex="0"
            @click="openChat(c.peerId)"
            @keyup.enter="openChat(c.peerId)"
          >
            <el-avatar :size="40" :src="c.peerAvatar || ''" class="avatar">
              {{ (c.peerNickname || '?').charAt(0) }}
            </el-avatar>
            <div class="entry-main">
              <div class="entry-top">
                <span class="entry-name">{{ c.peerNickname || '未命名用户' }}</span>
                <time class="entry-time">{{ formatTime(c.lastMessageAt) }}</time>
              </div>
              <div class="entry-bottom">
                <span class="entry-preview">{{ c.lastMessagePreview || '暂无消息' }}</span>
                <span v-if="c.unreadCount > 0" class="unread-badge">
                  {{ badgeText(c.unreadCount) }}
                </span>
              </div>
            </div>
            <span v-if="!c.canSend" class="entry-tag">非好友</span>
          </li>
        </ul>
        <div v-if="conversations.total > pageSize" class="pagination">
          <el-pagination
            background
            layout="prev, pager, next, total"
            :total="conversations.total"
            :page-size="pageSize"
            :current-page="conversations.pageNum"
            @current-change="loadConversations"
          />
        </div>
      </template>
    </template>

    <!-- 好友列表 -->
    <template v-else-if="activeTab === 'friends'">
      <div v-if="friends.loading" class="card">
        <el-skeleton animated :rows="5" />
      </div>
      <div v-else-if="friends.error" class="card state-box">
        <p class="state-title">好友加载失败</p>
        <button type="button" class="text-btn" @click="loadFriends(1)">重新加载 →</button>
      </div>
      <div v-else-if="friends.records.length === 0" class="card state-box">
        <p class="hd-overline">Empty</p>
        <p class="state-title">还没有好友</p>
        <p class="state-desc">互相关注后自动成为好友</p>
      </div>
      <template v-else>
        <ul class="entry-list card">
          <li
            v-for="f in friends.records"
            :key="f.id"
            class="entry-item"
            role="link"
            tabindex="0"
            @click="openChat(f.id)"
            @keyup.enter="openChat(f.id)"
          >
            <el-avatar :size="40" :src="f.avatar || ''" class="avatar">
              {{ (f.nickname || '?').charAt(0) }}
            </el-avatar>
            <div class="entry-main">
              <div class="entry-top">
                <span class="entry-name">{{ f.nickname || '未命名用户' }}</span>
                <time v-if="f.lastMessageAt" class="entry-time">{{ formatTime(f.lastMessageAt) }}</time>
              </div>
              <div class="entry-bottom">
                <span class="entry-preview">
                  {{ f.lastMessagePreview || '还没有聊过，打个招呼吧' }}
                </span>
                <span v-if="f.unreadCount > 0" class="unread-badge">
                  {{ badgeText(f.unreadCount) }}
                </span>
              </div>
            </div>
            <button type="button" class="outline-btn" @click.stop="openChat(f.id)">发私信</button>
          </li>
        </ul>
        <div v-if="friends.total > pageSize" class="pagination">
          <el-pagination
            background
            layout="prev, pager, next, total"
            :total="friends.total"
            :page-size="pageSize"
            :current-page="friends.pageNum"
            @current-change="loadFriends"
          />
        </div>
      </template>
    </template>

    <!-- 关注通知列表 -->
    <template v-else>
      <div v-if="follows.loading" class="card">
        <el-skeleton animated :rows="4" />
      </div>
      <div v-else-if="follows.error" class="card state-box">
        <p class="state-title">关注通知加载失败</p>
        <button type="button" class="text-btn" @click="loadFollows(1)">重新加载 →</button>
      </div>
      <div v-else-if="follows.records.length === 0" class="card state-box">
        <p class="hd-overline">Empty</p>
        <p class="state-title">还没有新的关注</p>
        <p class="state-desc">有人关注你时会出现在这里</p>
      </div>
      <template v-else>
        <ul class="entry-list card">
          <li v-for="n in follows.records" :key="n.userId" class="entry-item">
            <el-avatar
              :size="40"
              :src="n.avatar || ''"
              class="avatar"
              role="link"
              tabindex="0"
              @click="openUser(n.userId)"
              @keyup.enter="openUser(n.userId)"
            >
              {{ (n.nickname || '?').charAt(0) }}
            </el-avatar>
            <div class="entry-main">
              <div class="entry-top">
                <span class="entry-name">
                  {{ n.nickname || '未命名用户' }}
                  <span class="notify-text">关注了你</span>
                  <span v-if="n.friend" class="entry-tag">好友</span>
                </span>
                <time class="entry-time">{{ formatTime(n.followedAt) }}</time>
              </div>
              <div class="entry-bottom">
                <span class="entry-preview">点击头像进入对方主页</span>
              </div>
            </div>
            <button
              v-if="!n.following"
              type="button"
              class="outline-btn"
              :disabled="n._busy"
              @click="onFollowBack(n)"
            >
              {{ n._busy ? '处理中…' : '回关' }}
            </button>
            <span v-else class="followed-tag">已关注</span>
          </li>
        </ul>
        <div v-if="follows.total > pageSize" class="pagination">
          <el-pagination
            background
            layout="prev, pager, next, total"
            :total="follows.total"
            :page-size="pageSize"
            :current-page="follows.pageNum"
            @current-change="loadFollows"
          />
        </div>
      </template>
    </template>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { followUser, listFriends } from '../api/social'
import { listConversations, listFollowNotifications } from '../api/message'
import { useNotificationStore } from '../stores/notification'

const route = useRoute()
const router = useRouter()
const notification = useNotificationStore()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 合法页签：会话 / 好友 / 关注通知 */
const TABS = ['conversations', 'friends', 'follows']

/** 生成一份空的分页列表状态 */
function emptyList() {
  return { records: [], total: 0, pageNum: 1, loading: false, error: false, loaded: false }
}

/** 会话列表状态 */
const conversations = reactive(emptyList())
/** 好友列表状态 */
const friends = reactive(emptyList())
/** 关注通知列表状态 */
const follows = reactive(emptyList())

/** 从地址栏 query.tab 解析初始页签（支持 ?tab=friends|follows，缺省为会话） */
function resolveTab() {
  const tab = route.query.tab
  return TABS.includes(tab) ? tab : 'conversations'
}

/** 当前页签 */
const activeTab = ref(resolveTab())

/** 角标数字：超过 99 显示 99+ */
function badgeText(count) {
  return count > 99 ? '99+' : String(count)
}

/** 格式化时间：yyyy-MM-dd HH:mm */
function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

/** 进入与指定用户的聊天页 */
function openChat(peerId) {
  if (peerId) router.push(`/messages/${peerId}`)
}

/** 进入关注者公开主页 */
function openUser(userId) {
  if (userId) router.push(`/users/${userId}`)
}

/** 加载会话列表分页 */
async function loadConversations(page = 1) {
  if (conversations.loading) return
  conversations.loading = true
  conversations.error = false
  try {
    const res = await listConversations(page, pageSize)
    conversations.records = res?.records || []
    conversations.total = res?.total || 0
    conversations.pageNum = page
    conversations.loaded = true
  } catch {
    conversations.error = true
  } finally {
    conversations.loading = false
  }
}

/** 加载好友列表分页 */
async function loadFriends(page = 1) {
  if (friends.loading) return
  friends.loading = true
  friends.error = false
  try {
    const res = await listFriends(page, pageSize)
    friends.records = res?.records || []
    friends.total = res?.total || 0
    friends.pageNum = page
    friends.loaded = true
  } catch {
    friends.error = true
  } finally {
    friends.loading = false
  }
}

/** 加载关注通知分页；请求即批量置已读，完成后刷新角标 store */
async function loadFollows(page = 1) {
  if (follows.loading) return
  follows.loading = true
  follows.error = false
  try {
    const res = await listFollowNotifications(page, pageSize)
    follows.records = (res?.records || []).map((n) => ({ ...n, _busy: false }))
    follows.total = res?.total || 0
    follows.pageNum = page
    follows.loaded = true
    notification.refresh()
  } catch {
    follows.error = true
  } finally {
    follows.loading = false
  }
}

/** 回关关注通知中的用户，成功后更新该条目的关注/好友态 */
async function onFollowBack(item) {
  if (!item || item._busy) return
  item._busy = true
  try {
    const res = await followUser(item.userId)
    if (res && typeof res.following === 'boolean') {
      item.following = res.following
      item.friend = !!res.friend
    } else {
      item.following = true
    }
    ElMessage.success(item.friend ? '已回关，你们已成为好友' : '已回关')
  } catch {
    // 失败保留原状态，错误提示由请求拦截器统一给出
  } finally {
    item._busy = false
  }
}

/** 切换页签并按需加载数据（同步地址栏 query，便于直接定位与刷新保持） */
function switchTab(tab) {
  if (!TABS.includes(tab) || tab === activeTab.value) return
  activeTab.value = tab
  const query = tab === 'conversations' ? {} : { tab }
  router.replace({ path: '/messages', query })
  ensureLoaded(tab)
}

/** 当前页签数据未加载时按需加载 */
function ensureLoaded(tab) {
  if (tab === 'conversations' && !conversations.loaded && !conversations.loading) loadConversations(1)
  if (tab === 'friends' && !friends.loaded && !friends.loading) loadFriends(1)
  if (tab === 'follows' && !follows.loaded && !follows.loading) loadFollows(1)
}

// 地址栏 query.tab 变化（如从「我的」进入 /messages?tab=friends）时切换页签
watch(
  () => route.query.tab,
  () => {
    const tab = resolveTab()
    if (tab !== activeTab.value) {
      activeTab.value = tab
      ensureLoaded(tab)
    }
  }
)

onMounted(async () => {
  notification.refresh()
  await ensureLoaded(activeTab.value)
})
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-4) var(--hd-space-4) var(--hd-space-6);
}

/* ---- 页头 ---- */
.page-head {
  padding-bottom: var(--hd-space-3);
  border-bottom: var(--hd-hairline-strong);
}
.head-title {
  margin-top: 8px;
  font-size: 36px;
  line-height: 1.2;
  letter-spacing: 0.04em;
}

/* ---- 页签 ---- */
.tabs {
  display: flex;
  gap: var(--hd-space-3);
  border-bottom: var(--hd-hairline);
  margin-top: var(--hd-space-1);
}
.tab-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: none;
  border-bottom: 2px solid transparent;
  background: none;
  padding: 8px 2px;
  margin-bottom: -1px;
  color: var(--hd-neutral-500);
  font-family: inherit;
  font-size: var(--hd-text-body);
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: color var(--hd-duration-fast) ease-out,
    border-color var(--hd-duration-fast) ease-out;
}
.tab-btn:hover {
  color: var(--hd-ink);
}
.tab-btn.active {
  color: var(--hd-ink);
  border-bottom-color: var(--hd-primary-600);
}
.tab-count {
  min-width: 18px;
  padding: 0 5px;
  border-radius: var(--hd-radius-base);
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  text-align: center;
  font-variant-numeric: tabular-nums;
}

/* ---- 列表容器 ---- */
.card {
  border: var(--hd-hairline);
  border-radius: var(--hd-radius-base);
  background: var(--hd-paper);
  padding: var(--hd-space-2);
}
.entry-list {
  list-style: none;
  padding: 0;
  margin: 0;
}
.entry-item {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
  padding: 12px var(--hd-space-1);
  border-bottom: var(--hd-hairline);
  cursor: pointer;
  transition: background-color var(--hd-duration-fast) ease-out;
}
.entry-item:last-child {
  border-bottom: none;
}
.entry-item:hover {
  background-color: var(--hd-neutral-100);
}
.avatar {
  flex-shrink: 0;
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
  font-family: var(--hd-font-display);
}
.entry-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.entry-top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--hd-space-1);
}
.entry-name {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: var(--hd-font-weight-medium);
  color: var(--hd-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.notify-text {
  color: var(--hd-neutral-500);
  font-weight: var(--hd-font-weight-regular);
  font-size: var(--hd-text-caption);
}
.entry-time {
  flex-shrink: 0;
  color: var(--hd-neutral-400);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  letter-spacing: 0.04em;
}
.entry-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--hd-space-1);
}
.entry-preview {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
  line-height: var(--hd-text-caption-line);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.unread-badge {
  flex-shrink: 0;
  min-width: 18px;
  padding: 0 5px;
  border-radius: var(--hd-radius-base);
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  text-align: center;
  font-variant-numeric: tabular-nums;
}
.entry-tag {
  flex-shrink: 0;
  padding: 1px 6px;
  border: var(--hd-hairline-strong);
  border-radius: var(--hd-radius-base);
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  letter-spacing: 0.08em;
}
.outline-btn {
  flex-shrink: 0;
  padding: 5px 12px;
  border: 1px solid var(--hd-primary-600);
  border-radius: var(--hd-radius-base);
  background: transparent;
  color: var(--hd-primary-700);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  cursor: pointer;
  transition: background-color var(--hd-duration-fast), color var(--hd-duration-fast);
}
.outline-btn:hover {
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
}
.outline-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.followed-tag {
  flex-shrink: 0;
  padding: 5px 12px;
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-caption);
}

/* ---- 状态与分页 ---- */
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
.state-desc {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
}
.text-btn {
  margin-top: var(--hd-space-1);
  border: none;
  background: none;
  color: var(--hd-primary-700);
  font-family: inherit;
  font-size: var(--hd-text-caption);
  letter-spacing: 0.08em;
  cursor: pointer;
}
.pagination {
  display: flex;
  justify-content: center;
  padding: var(--hd-space-1) 0;
}

@media (max-width: 720px) {
  .page {
    padding: var(--hd-space-3) var(--hd-space-2) var(--hd-space-5);
  }
  .head-title {
    font-size: 28px;
  }
}
</style>
