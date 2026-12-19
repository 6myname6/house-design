<template>
  <div class="page">
    <header class="page-head hd-rise">
      <router-link to="/messages" class="back-link">← 消息</router-link>
      <div class="head-text">
        <p class="hd-overline">Messages — Follows</p>
        <h2 class="head-title">新关注我的</h2>
      </div>
    </header>

    <div v-if="list.loading" class="card">
      <el-skeleton animated :rows="4" />
    </div>
    <div v-else-if="list.error" class="card state-box">
      <p class="state-title">关注通知加载失败</p>
      <button type="button" class="text-btn" @click="load(1)">重新加载 →</button>
    </div>
    <div v-else-if="list.records.length === 0" class="card state-box">
      <p class="hd-overline">Empty</p>
      <p class="state-title">还没有新的关注</p>
      <p class="state-desc">有人关注你时会出现在这里</p>
    </div>
    <template v-else>
      <ul class="entry-list card">
        <li v-for="n in list.records" :key="n.userId" class="entry-item">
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
import { ElMessage } from 'element-plus'
import { followUser } from '../api/social'
import { listFollowNotifications } from '../api/message'
import { useNotificationStore } from '../stores/notification'

const router = useRouter()
const notification = useNotificationStore()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 关注通知列表状态 */
const list = reactive({
  records: [],
  total: 0,
  pageNum: 1,
  loading: false,
  error: false
})

/** 格式化时间：yyyy-MM-dd HH:mm */
function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

/** 进入关注者公开主页 */
function openUser(userId) {
  if (userId) router.push(`/users/${userId}`)
}

/** 加载关注通知分页；请求即批量置已读，完成后刷新角标 */
async function load(page = 1) {
  if (list.loading) return
  list.loading = true
  list.error = false
  try {
    const res = await listFollowNotifications(page, pageSize)
    list.records = (res?.records || []).map((n) => ({ ...n, _busy: false }))
    list.total = res?.total || 0
    list.pageNum = page
    notification.refresh()
  } catch {
    list.error = true
  } finally {
    list.loading = false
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
  align-items: center;
  gap: var(--hd-space-1);
  padding: 12px var(--hd-space-1);
  border-bottom: var(--hd-hairline);
}
.entry-item:last-child {
  border-bottom: none;
}
.avatar {
  flex-shrink: 0;
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
  font-family: var(--hd-font-display);
  cursor: pointer;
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
