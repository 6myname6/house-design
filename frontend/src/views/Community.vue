<template>
  <div class="page">
    <header class="page-header">
      <h2 class="title">装修小圈</h2>
      <el-button type="primary" @click="openPublish">发表动态</el-button>
    </header>

    <!-- 帖子流页签：全部 / 关注 -->
    <div class="feed-tabs" role="tablist">
      <button
        type="button"
        class="feed-tab"
        :class="{ active: activeTab === 'all' }"
        role="tab"
        :aria-selected="activeTab === 'all'"
        @click="switchTab('all')"
      >
        全部
      </button>
      <button
        type="button"
        class="feed-tab"
        :class="{ active: activeTab === 'following' }"
        role="tab"
        :aria-selected="activeTab === 'following'"
        @click="switchTab('following')"
      >
        关注
      </button>
    </div>

    <!-- 加载骨架屏 -->
    <div v-if="loading" class="post-list">
      <div v-for="i in 3" :key="i" class="post-card">
        <el-skeleton animated>
          <template #template>
            <el-skeleton-item variant="circle" class="sk-avatar" />
            <div class="sk-main">
              <el-skeleton-item variant="h3" class="sk-line short" />
              <el-skeleton-item variant="text" class="sk-line" />
              <el-skeleton-item variant="text" class="sk-line" />
            </div>
          </template>
        </el-skeleton>
      </div>
    </div>

    <!-- 加载失败 -->
    <div v-else-if="loadError" class="state-box">
      <el-empty description="小圈加载失败">
        <el-button type="primary" plain @click="load()">重新加载</el-button>
      </el-empty>
    </div>

    <!-- 空态 -->
    <div v-else-if="posts.length === 0" class="state-box">
      <el-empty v-if="activeTab === 'following'" description="关注的人还没有发布动态">
        <el-button type="primary" plain @click="switchTab('all')">看看全部</el-button>
      </el-empty>
      <el-empty v-else description="还没有动态，来发第一条吧">
        <el-button type="primary" @click="openPublish">发表动态</el-button>
      </el-empty>
    </div>

    <!-- 帖子流 -->
    <div v-else class="post-list">
      <article v-for="p in posts" :key="p.id" class="post-card">
        <header class="post-head">
          <el-avatar
            :size="40"
            :src="p.authorAvatar || ''"
            class="post-avatar"
            role="link"
            tabindex="0"
            @click.stop="openUser(p)"
            @keyup.enter.stop="openUser(p)"
          >
            {{ (p.authorName || '?').charAt(0) }}
          </el-avatar>
          <div
            class="post-author"
            role="link"
            tabindex="0"
            @click.stop="openUser(p)"
            @keyup.enter.stop="openUser(p)"
          >
            <div class="name">{{ p.authorName }}</div>
            <time class="time">{{ formatTime(p.createdAt) }}</time>
          </div>
          <button
            v-if="p.userId === userStore.userInfo?.id"
            type="button"
            class="post-del"
            title="删除帖子"
            @click="onDeletePost(p)"
          >
            删除
          </button>
        </header>

        <div class="post-body" role="link" tabindex="0" @click="openDetail(p)" @keyup.enter="openDetail(p)">
          <p v-if="p.content" class="post-content">{{ p.content }}</p>

          <div v-if="visibleImages(p.images).length" class="post-images" :class="{ single: visibleImages(p.images).length === 1 }">
            <img
              v-for="(img, i) in p.images"
              :key="img + i"
              :src="img"
              v-show="!brokenImages.has(img)"
              class="post-img"
              alt=""
              loading="lazy"
              @error="brokenImages.add(img)"
            />
          </div>
        </div>

        <footer class="post-actions">
          <button
            type="button"
            class="action-btn"
            :class="{ liked: p.likedByMe }"
            @click="onLike(p)"
          >
            <span aria-hidden="true">{{ p.likedByMe ? '❤️' : '🤍' }}</span>
            <span>觉得赞</span>
            <span class="count">{{ p.likeCount || 0 }}</span>
          </button>
          <button type="button" class="action-btn" @click="toggleComments(p)">
            <span aria-hidden="true">💬</span>
            <span>评论 {{ p.commentCount || 0 }}</span>
          </button>
        </footer>

        <!-- 评论区：评论/回复/点赞/删除统一由公共组件承担，列表页与详情页共用 -->
        <div v-if="expandedId === p.id" class="comment-panel">
          <PostComments :post-id="p.id" @count-change="(delta) => onCommentCountChange(p, delta)" />
        </div>
      </article>

      <!-- 页码分页（全部帖子） -->
      <div v-if="activeTab === 'all' && total > pageSize" class="pagination">
        <el-pagination
          background
          layout="prev, pager, next, total"
          :total="total"
          :page-size="pageSize"
          :current-page="pageNum"
          @current-change="onPageChange"
        />
      </div>
      <!-- 关注信息流：游标分页，加载更多 -->
      <div v-if="activeTab === 'following'" class="load-more">
        <el-button v-if="hasMore" plain :loading="loadingMore" @click="loadMore">加载更多</el-button>
        <span v-else class="load-more-end">没有更多了</span>
      </div>
    </div>

    <!-- 发表动态弹窗 -->
    <el-dialog v-model="publishVisible" title="发表动态" width="min(480px, 92%)">
      <el-input
        v-model="publishForm.content"
        type="textarea"
        :rows="4"
        maxlength="500"
        show-word-limit
        placeholder="分享你的装修灵感…"
      />
      <div class="publish-images">
        <label v-for="(img, i) in publishForm.images" :key="i" class="publish-img" :for="`publish-file-${i}`">
          <img :src="img" alt="" />
        </label>
        <label v-if="publishForm.images.length < 9" class="publish-add" for="publish-file">
          <span aria-hidden="true">＋</span>
        </label>
        <p v-if="publishForm.images.length" class="publish-imgs-tip">点击图片可替换，最多 9 张</p>
      </div>
      <input
        v-for="(img, i) in publishForm.images"
        :key="i"
        :id="`publish-file-${i}`"
        type="file"
        class="file-hide"
        accept=".jpg,.jpeg,.png,.gif,.webp"
        @change="onReplace(i, $event)"
      />
      <input id="publish-file" type="file" class="file-hide" accept=".jpg,.jpeg,.png,.gif,.webp" multiple @change="onAddFiles" />
      <template #footer>
        <el-button @click="publishVisible = false">取消</el-button>
        <el-button type="primary" :loading="publishing" :disabled="!canPublish" @click="publish">发布</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, reactive, ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import { useNotificationStore } from '../stores/notification'
import { listPosts, listFollowingPosts, createPost, toggleLike, deletePost } from '../api/post'
import { uploadFile } from '../api/file'
import PostComments from '../components/PostComments.vue'

const userStore = useUserStore()
const notification = useNotificationStore()
const router = useRouter()

/** 当前帖子流页签：all=全部，following=我关注的用户 */
const activeTab = ref('all')

const posts = ref([])
const loading = ref(false)
// 加载失败的图片 URL 集合（裂图自动隐藏；刷新列表时清空，给 URL 恢复的机会）
const brokenImages = ref(new Set())
function visibleImages(images) {
  if (!images || !images.length) return []
  return images.filter((u) => u && !brokenImages.value.has(u))
}
const loadError = ref(false)
const pageNum = ref(1)
const pageSize = 20
// 帖子总条数（驱动「全部」页码分页）
const total = ref(0)
// 关注信息流游标分页状态（C-13）
const nextCursor = ref(null)
const hasMore = ref(false)
const loadingMore = ref(false)

const publishVisible = ref(false)
const publishing = ref(false)
const publishForm = reactive({ content: '', images: [] })

const canPublish = computed(() => publishForm.content.trim() || publishForm.images.length)

onMounted(async () => {
  userStore.userInfo ?? (await userStore.fetchMe())
  await load()
})

async function load() {
  loading.value = true
  loadError.value = false
  brokenImages.value = new Set() // 重新加载时重置裂图标记
  try {
    await fetchPage(1)
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

// 页码切换：直接替换当前页数据
async function onPageChange(page) {
  loading.value = true
  brokenImages.value = new Set()
  try {
    await fetchPage(page)
  } catch {
    // 翻页失败保留原列表，不把整页切成错误态
  } finally {
    loading.value = false
  }
}

async function fetchPage(page) {
  // 关注信息流走游标分页：首次加载不带 cursor，服务端推进已读水位并清零小圈红点
  if (activeTab.value === 'following') {
    const res = await listFollowingPosts('', pageSize)
    posts.value = res.records || []
    nextCursor.value = res.nextCursor || null
    hasMore.value = !!res.hasMore
    pageNum.value = 1
    total.value = 0
    notification.refresh()
    return
  }
  const res = await listPosts(page, pageSize)
  posts.value = res.records || []
  total.value = res.total || 0
  pageNum.value = page
  nextCursor.value = null
  hasMore.value = false
}

// 关注信息流加载更多：携带游标追加并按帖子 ID 去重
async function loadMore() {
  if (activeTab.value !== 'following' || loadingMore.value || !hasMore.value || !nextCursor.value) return
  loadingMore.value = true
  try {
    const res = await listFollowingPosts(nextCursor.value, pageSize)
    const incoming = res.records || []
    const seen = new Set(posts.value.map((p) => p.id))
    posts.value = posts.value.concat(incoming.filter((p) => !seen.has(p.id)))
    nextCursor.value = res.nextCursor || null
    hasMore.value = !!res.hasMore
  } catch {
    // 加载更多失败保留已有列表，用户可重试
  } finally {
    loadingMore.value = false
  }
}

/** 切换页签：重置分页与展开评论后重新加载 */
function switchTab(tab) {
  if (tab === activeTab.value) return
  activeTab.value = tab
  expandedId.value = null
  nextCursor.value = null
  hasMore.value = false
  loadingMore.value = false
  load()
}

function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

/* ---- 点赞 ---- */
async function onLike(p) {
  // 请求进行中忽略连点，防止乐观更新连续翻转造成计数错乱
  if (p._liking) return
  const prevLiked = !!p.likedByMe
  const prevCount = Number.isInteger(p.likeCount) ? p.likeCount : 0
  const nextLiked = !prevLiked
  p._liking = true
  // 乐观更新
  p.likedByMe = nextLiked
  p.likeCount = Math.max(0, prevCount + (nextLiked ? 1 : -1))
  try {
    const res = await toggleLike(p.id)
    // 服务端返回为唯一真相；但字段异常（缺字段/类型错）时不盲目覆盖，保留乐观结果
    if (res && typeof res.liked === 'boolean') {
      p.likedByMe = res.liked
      p.likeCount = Number.isInteger(res.likeCount)
        ? res.likeCount
        : Math.max(0, prevCount + (res.liked ? 1 : -1))
    }
  } catch {
    p.likedByMe = prevLiked
    p.likeCount = prevCount
  } finally {
    p._liking = false
  }
}

/* ---- 删除帖子 ---- */
async function onDeletePost(p) {
  try {
    await ElMessageBox.confirm('确定删除这条动态吗？删除后不可恢复。', '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await deletePost(p.id)
  ElMessage.success('已删除')
  posts.value = posts.value.filter((x) => x.id !== p.id)
  total.value = Math.max(0, total.value - 1)
  // 删空当前页且不是第一页时，回退到上一页
  if (posts.value.length === 0 && pageNum.value > 1) {
    await onPageChange(pageNum.value - 1)
  }
}

/* ---- 评论 ---- */
const expandedId = ref(null) // 当前展开评论区的帖子 ID

// 展开/收起评论区；评论数据由 PostComments 挂载后自行加载
function toggleComments(p) {
  expandedId.value = expandedId.value === p.id ? null : p.id
}

// 子组件增删评论后，按变化量同步帖子评论数
function onCommentCountChange(p, delta) {
  p.commentCount = Math.max(0, (p.commentCount || 0) + delta)
}

/* ---- 跳转详情 ---- */
function openDetail(p) {
  router.push(`/posts/${p.id}`)
}

/* ---- 跳转作者主页 ---- */
function openUser(p) {
  if (p?.userId) router.push(`/users/${p.userId}`)
}

/* ---- 发表动态 ---- */
function openPublish() {
  publishForm.content = ''
  publishForm.images = []
  publishVisible.value = true
}

async function onAddFiles(e) {
  const files = Array.from(e.target.files || [])
  const ALLOWED = ['jpg', 'jpeg', 'png', 'gif', 'webp']
  const need = 9 - publishForm.images.length
  let left = files.slice(0, need)
  const bad = left.some((f) => !ALLOWED.includes((f.name.split('.').pop() || '').toLowerCase()))
  if (bad) {
    ElMessage.error('仅支持 jpg/jpeg/png/gif/webp 格式')
  }
  left = left.filter((f) => ALLOWED.includes((f.name.split('.').pop() || '').toLowerCase()))
  for (const f of left) {
    const url = await uploadFile(f)
    publishForm.images.push(url)
  }
  e.target.value = ''
}

async function onReplace(i, e) {
  const file = e.target.files?.[0]
  const ALLOWED = ['jpg', 'jpeg', 'png', 'gif', 'webp']
  if (!file) return
  const ext = (file.name.split('.').pop() || '').toLowerCase()
  if (!ALLOWED.includes(ext)) {
    ElMessage.error('仅支持 jpg/jpeg/png/gif/webp 格式')
    e.target.value = ''
    return
  }
  const url = await uploadFile(file)
  publishForm.images[i] = url
  e.target.value = ''
}

async function publish() {
  publishing.value = true
  try {
    await createPost({
      content: publishForm.content.trim(),
      images: publishForm.images
    })
    ElMessage.success('发布成功')
    publishVisible.value = false
    load()
  } finally {
    publishing.value = false
  }
}
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-2) var(--hd-space-2) var(--hd-space-4);
}
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--hd-space-2);
  padding: var(--hd-space-1) 0 var(--hd-space-2);
}
.title {
  margin: 0;
  font-size: var(--hd-text-h1);
  line-height: var(--hd-text-h1-line);
  font-weight: var(--hd-font-weight-medium);
}
/* 帖子流页签：全部 / 关注 */
.feed-tabs {
  display: flex;
  gap: var(--hd-space-3);
  border-bottom: var(--hd-hairline);
  margin-bottom: var(--hd-space-2);
}
.feed-tab {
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
.feed-tab:hover {
  color: var(--hd-ink);
}
.feed-tab.active {
  color: var(--hd-ink);
  border-bottom-color: var(--hd-primary-600);
}
.post-list {
  display: flex;
  flex-direction: column;
  gap: var(--hd-space-2);
}
.load-more {
  display: flex;
  justify-content: center;
  padding: var(--hd-space-2) 0;
}
.load-more-end {
  color: var(--hd-neutral-400);
  font-family: var(--hd-font-mono);
  font-size: var(--hd-text-caption);
  letter-spacing: 0.06em;
}
.post-card {
  background: #fff;
  border: 1px solid var(--hd-neutral-200);
  border-radius: var(--hd-radius-lg);
  padding: var(--hd-space-2);
}
.post-head {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
}
.post-avatar {
  background: var(--hd-primary-600);
  color: #fff;
  cursor: pointer;
}
.post-author {
  cursor: pointer;
}
.name {
  font-weight: var(--hd-font-weight-medium);
}
.time {
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-overline);
}
.post-del {
  margin-left: auto;
  border: none;
  background: none;
  padding: 4px 8px;
  border-radius: var(--hd-radius-base);
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-overline);
  cursor: pointer;
}
.post-del:hover {
  color: var(--hd-danger);
  background: var(--hd-neutral-100);
}
.post-content {
  margin: var(--hd-space-1) 0 var(--hd-space-1);
  white-space: pre-wrap;
  word-break: break-word;
}
/* 正文与图片区可点击进入详情；点赞/删除/评论按钮在卡片其他区域，不受影响 */
.post-body {
  cursor: pointer;
}
.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  margin-bottom: var(--hd-space-1);
}
.post-images.single {
  grid-template-columns: minmax(0, 240px);
}
.post-img {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: var(--hd-radius-base);
}
.post-actions {
  display: flex;
  gap: var(--hd-space-2);
  border-top: 1px solid var(--hd-neutral-100);
  padding-top: var(--hd-space-1);
}
.action-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: none;
  background: none;
  padding: 4px 8px;
  border-radius: var(--hd-radius-base);
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
  cursor: pointer;
  transition: background-color var(--hd-duration-fast) ease-out, color var(--hd-duration-fast) ease-out;
}
.action-btn:hover {
  background: var(--hd-neutral-100);
}
.action-btn.liked {
  color: var(--hd-danger);
}
.count {
  font-variant-numeric: tabular-nums;
}

/* 评论区 */
.comment-panel {
  margin-top: var(--hd-space-1);
  padding-top: var(--hd-space-1);
  border-top: 1px solid var(--hd-neutral-100);
  background: var(--hd-neutral-50);
  border-radius: 0 0 var(--hd-radius-lg) var(--hd-radius-lg);
}
.pagination {
  display: flex;
  justify-content: center;
  padding: var(--hd-space-2) 0;
}
.state-box {
  padding: var(--hd-space-4) 0;
}

/* 骨架屏 */
.sk-avatar {
  float: left;
  margin-right: 12px;
  width: 40px;
  height: 40px;
}
.sk-main {
  overflow: hidden;
}
.sk-line {
  margin-top: 8px;
}
.sk-line.short {
  width: 40%;
}

/* 发帖弹窗 */
.publish-images {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: var(--hd-space-2);
}
.publish-img,
.publish-add {
  width: 80px;
  height: 80px;
  border-radius: var(--hd-radius-base);
  overflow: hidden;
  border: 1px dashed var(--hd-neutral-300);
}
.publish-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.publish-add {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--hd-neutral-100);
  color: var(--hd-neutral-400);
  font-size: 24px;
  cursor: pointer;
}
.publish-imgs-tip {
  width: 100%;
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-overline);
}
.file-hide {
  position: absolute;
  width: 1px;
  height: 1px;
  opacity: 0;
  overflow: hidden;
  clip: rect(0 0 0 0);
}
</style>