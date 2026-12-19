<template>
  <div class="page">
    <header class="page-head hd-rise">
      <router-link to="/profile" class="back-link">← 我的</router-link>
      <div class="head-text">
        <p class="hd-overline">Profile — Friends</p>
        <h2 class="head-title">我的好友</h2>
      </div>
    </header>

    <div v-if="list.loading" class="card">
      <el-skeleton animated :rows="5" />
    </div>
    <div v-else-if="list.error" class="card state-box">
      <p class="state-title">好友加载失败</p>
      <button type="button" class="text-btn" @click="load(1)">重新加载 →</button>
    </div>
    <div v-else-if="list.records.length === 0" class="card state-box">
      <p class="hd-overline">Empty</p>
      <p class="state-title">还没有好友</p>
      <p class="state-desc">互相关注后自动成为好友</p>
    </div>
    <template v-else>
      <ul class="entry-list card">
        <li
          v-for="f in list.records"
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
import { listFriends } from '../api/social'

const router = useRouter()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 好友列表状态 */
const list = reactive({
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

/** 进入与指定好友的聊天页 */
function openChat(peerId) {
  if (peerId) router.push(`/messages/${peerId}`)
}

/** 加载好友列表分页 */
async function load(page = 1) {
  if (list.loading) return
  list.loading = true
  list.error = false
  try {
    const res = await listFriends(page, pageSize)
    list.records = res?.records || []
    list.total = res?.total || 0
    list.pageNum = page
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
