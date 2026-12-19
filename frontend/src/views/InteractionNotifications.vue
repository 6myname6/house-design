<template>
  <div class="page">
    <header class="page-head hd-rise">
      <router-link to="/messages" class="back-link">← 消息</router-link>
      <div class="head-text">
        <p class="hd-overline">Messages — Interactions</p>
        <h2 class="head-title">互动消息</h2>
      </div>
    </header>

    <div v-if="list.loading" class="card">
      <el-skeleton animated :rows="5" />
    </div>
    <div v-else-if="list.error" class="card state-box">
      <p class="state-title">互动消息加载失败</p>
      <button type="button" class="text-btn" @click="load(1)">重新加载 →</button>
    </div>
    <div v-else-if="list.records.length === 0" class="card state-box">
      <p class="hd-overline">Empty</p>
      <p class="state-title">还没有互动消息</p>
      <p class="state-desc">你的帖子收到点赞、评论或回复时，会在这里提醒你</p>
    </div>
    <template v-else>
      <ul class="entry-list card">
        <li
          v-for="item in list.records"
          :key="item.id"
          class="entry-item"
          :class="{ clickable: !!item.postId }"
          :role="item.postId ? 'link' : undefined"
          :tabindex="item.postId ? 0 : undefined"
          @click="openPost(item)"
          @keyup.enter="openPost(item)"
        >
          <el-avatar :size="40" :src="item.actorAvatar || ''" class="avatar">
            {{ (item.actorNickname || '?').charAt(0) }}
          </el-avatar>
          <div class="entry-main">
            <div class="entry-top">
              <span class="entry-name">
                {{ item.actorNickname || '某用户' }}
                <span class="action-tag">{{ actionLabel(item.type) }}</span>
              </span>
              <time class="entry-time">{{ formatTime(item.createdAt) }}</time>
            </div>
            <p class="entry-content">{{ item.content }}</p>
          </div>
          <span v-if="item.postId" class="entry-arrow" aria-hidden="true">→</span>
        </li>
      </ul>
      <div v-if="list.total > pageSize" class="pagination">
        <el-pagination
          background
          layout="prev, pager, next, total"
          :total="list.total"
          :page-size="pageSize"
          :current-page="list.pageNum"
          @current-change="load"
        />
      </div>
    </template>
  </div>
</template>

<script setup>
import { onMounted, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { listInteractionNotifications } from '../api/message'
import { useNotificationStore } from '../stores/notification'

const router = useRouter()
const notification = useNotificationStore()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 互动消息列表状态 */
const list = reactive({
  records: [],
  total: 0,
  pageNum: 1,
  loading: false,
  error: false
})

/** 通知类型（3=赞 / 4=评论 / 5=回复）对应的动作短标签 */
function actionLabel(type) {
  if (type === 3) return '赞了你'
  if (type === 4) return '评论了你'
  if (type === 5) return '回复了你'
  return '互动了你'
}

/** 格式化时间：yyyy-MM-dd HH:mm */
function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

/** 点击互动消息跳转对应帖子详情 */
function openPost(item) {
  if (item?.postId) router.push(`/posts/${item.postId}`)
}

/** 加载互动消息分页；请求即把服务端互动消息未读清零，随后刷新角标 */
async function load(page = 1) {
  if (list.loading) return
  list.loading = true
  list.error = false
  try {
    const res = await listInteractionNotifications(page, pageSize)
    list.records = res?.records || []
    list.total = res?.total || 0
    list.pageNum = page
    notification.refresh()
  } catch {
    list.error = true
  } finally {
    list.loading = false
  }
}

onMounted(() => load(1))
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-4) var(--hd-space-4) var(--hd-space-6);
}
.page-head {
  padding-bottom: var(--hd-space-3);
  border-bottom: var(--hd-hairline-strong);
}
.back-link {
  display: inline-block;
  margin-bottom: var(--hd-space-1);
  color: var(--hd-primary-700);
  font-size: var(--hd-text-caption);
  letter-spacing: 0.08em;
  text-decoration: none;
}
.head-title {
  margin-top: 8px;
  font-size: 36px;
  line-height: 1.2;
  letter-spacing: 0.04em;
}
.card {
  margin-top: var(--hd-space-2);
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
  align-items: flex-start;
  gap: var(--hd-space-1);
  padding: 12px var(--hd-space-1);
  border-bottom: var(--hd-hairline);
}
.entry-item:last-child {
  border-bottom: none;
}
.entry-item.clickable {
  cursor: pointer;
  transition: background-color var(--hd-duration-fast) ease-out;
}
.entry-item.clickable:hover {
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
.action-tag {
  padding: 1px 6px;
  border: var(--hd-hairline-strong);
  border-radius: var(--hd-radius-base);
  color: var(--hd-neutral-500);
  font-weight: var(--hd-font-weight-regular);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  letter-spacing: 0.08em;
}
.entry-time {
  flex-shrink: 0;
  color: var(--hd-neutral-400);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-overline);
  letter-spacing: 0.04em;
}
.entry-content {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
  line-height: var(--hd-text-caption-line);
  word-break: break-word;
}
.entry-arrow {
  flex-shrink: 0;
  align-self: center;
  color: var(--hd-primary-700);
}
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
