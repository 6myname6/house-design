<template>
  <div class="page">
    <header class="page-head hd-rise">
      <router-link to="/messages" class="back-link">← 消息</router-link>
      <div class="head-text">
        <p class="hd-overline">Messages — System</p>
        <h2 class="head-title">系统通知</h2>
      </div>
    </header>

    <div v-if="list.loading" class="card">
      <el-skeleton animated :rows="5" />
    </div>
    <div v-else-if="list.error" class="card state-box">
      <p class="state-title">系统通知加载失败</p>
      <button type="button" class="text-btn" @click="load(1)">重新加载 →</button>
    </div>
    <div v-else-if="list.records.length === 0" class="card state-box">
      <p class="hd-overline">Empty</p>
      <p class="state-title">还没有系统通知</p>
      <p class="state-desc">项目的装修效果图生成完成或失败时，会在这里提醒你</p>
    </div>
    <template v-else>
      <ul class="entry-list card">
        <li
          v-for="item in list.records"
          :key="item.id"
          class="entry-item"
          :class="{ clickable: !!item.projectId }"
          :role="item.projectId ? 'link' : undefined"
          :tabindex="item.projectId ? 0 : undefined"
          @click="openProject(item)"
          @keyup.enter="openProject(item)"
        >
          <span class="type-tag" :class="{ fail: item.type === 2 }">
            {{ item.type === 2 ? '失败' : '完成' }}
          </span>
          <div class="entry-main">
            <div class="entry-top">
              <span class="entry-name">{{ item.title }}</span>
              <time class="entry-time">{{ formatTime(item.createdAt) }}</time>
            </div>
            <p class="entry-content">{{ item.content }}</p>
          </div>
          <span v-if="item.projectId" class="entry-arrow" aria-hidden="true">→</span>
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
import { listSystemNotifications } from '../api/message'
import { useNotificationStore } from '../stores/notification'

const router = useRouter()
const notification = useNotificationStore()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 系统通知列表状态 */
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

/** 点击通知跳转对应项目详情 */
function openProject(item) {
  if (item?.projectId) router.push(`/projects/${item.projectId}`)
}

/** 加载系统通知分页；请求即把服务端系统通知未读清零，随后刷新角标 */
async function load(page = 1) {
  if (list.loading) return
  list.loading = true
  list.error = false
  try {
    const res = await listSystemNotifications(page, pageSize)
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
.type-tag {
  flex-shrink: 0;
  margin-top: 2px;
  padding: 1px 6px;
  border: 1px solid var(--hd-primary-600);
  border-radius: var(--hd-radius-base);
  color: var(--hd-primary-700);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  letter-spacing: 0.08em;
}
.type-tag.fail {
  border-color: var(--hd-danger);
  color: var(--hd-danger);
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
