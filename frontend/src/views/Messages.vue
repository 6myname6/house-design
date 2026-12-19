<template>
  <div class="page">
    <header class="page-head hd-rise">
      <div class="head-text">
        <p class="hd-overline">05 — Messages</p>
        <h2 class="head-title">消息</h2>
      </div>
    </header>

    <!-- 消息子列表入口：系统通知 / 互动消息 / 新关注我的 -->
    <section class="entry-list card category-list" aria-label="消息分类">
      <router-link to="/messages/system" class="entry-item category-item">
        <span class="category-no">01</span>
        <div class="entry-main">
          <div class="entry-top">
            <span class="entry-name">系统通知</span>
            <span v-if="notification.systemUnread > 0" class="unread-badge">
              {{ badgeText(notification.systemUnread) }}
            </span>
          </div>
          <span class="entry-preview">装修效果图生成完成或失败提醒</span>
        </div>
        <span class="entry-arrow" aria-hidden="true">→</span>
      </router-link>
      <router-link to="/messages/interactions" class="entry-item category-item">
        <span class="category-no">02</span>
        <div class="entry-main">
          <div class="entry-top">
            <span class="entry-name">互动消息</span>
            <span v-if="notification.interactionUnread > 0" class="unread-badge">
              {{ badgeText(notification.interactionUnread) }}
            </span>
          </div>
          <span class="entry-preview">帖子收到点赞、评论或回复</span>
        </div>
        <span class="entry-arrow" aria-hidden="true">→</span>
      </router-link>
      <router-link to="/messages/follows" class="entry-item category-item">
        <span class="category-no">03</span>
        <div class="entry-main">
          <div class="entry-top">
            <span class="entry-name">新关注我的</span>
            <span v-if="notification.followUnread > 0" class="unread-badge">
              {{ badgeText(notification.followUnread) }}
            </span>
          </div>
          <span class="entry-preview">有人关注了你，可回关成为好友</span>
        </div>
        <span class="entry-arrow" aria-hidden="true">→</span>
      </router-link>
    </section>

    <!-- 普通会话（父列表） -->
    <section class="conversation-section">
      <div class="section-head">
        <p class="hd-overline">Conversations</p>
        <h3 class="section-title">普通会话</h3>
      </div>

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
        <button type="button" class="text-btn" @click="openFriends">查看好友 →</button>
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
    </section>
  </div>
</template>

<script setup>
import { onMounted, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { listConversations } from '../api/message'
import { useNotificationStore } from '../stores/notification'

const router = useRouter()
const notification = useNotificationStore()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 会话列表状态 */
const conversations = reactive({
  records: [],
  total: 0,
  pageNum: 1,
  loading: false,
  error: false
})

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

/** 进入我的好友列表 */
function openFriends() {
  router.push('/friends')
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
  } catch {
    conversations.error = true
  } finally {
    conversations.loading = false
  }
}

onMounted(async () => {
  notification.refresh()
  await loadConversations(1)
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

/* ---- 分类入口 ---- */
.category-list {
  margin-top: var(--hd-space-2);
}
.category-item {
  text-decoration: none;
  color: inherit;
}
.category-no {
  flex-shrink: 0;
  width: 28px;
  color: var(--hd-neutral-400);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  letter-spacing: 0.1em;
}
.entry-arrow {
  flex-shrink: 0;
  color: var(--hd-primary-700);
  font-size: var(--hd-text-body);
}

/* ---- 普通会话 ---- */
.conversation-section {
  margin-top: var(--hd-space-3);
}
.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding-bottom: var(--hd-space-1);
}
.section-title {
  font-size: var(--hd-text-h3);
  font-weight: var(--hd-font-weight-medium);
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
