<template>
  <div class="page">
    <header class="page-header">
      <el-page-header @back="goBack">
        <template #content>
          <span class="title">帖子详情</span>
        </template>
        <template #extra>
          <el-button v-if="canDelete" type="danger" plain :loading="deleting" @click="onDeletePost">
            删除帖子
          </el-button>
        </template>
      </el-page-header>
    </header>

    <!-- 加载骨架 -->
    <div v-if="loading" class="card">
      <el-skeleton animated :rows="6" />
    </div>

    <!-- 帖子不存在 / 已删除 -->
    <div v-else-if="notFound" class="card state-box">
      <el-empty description="帖子不存在或已删除">
        <el-button type="primary" plain @click="goBack">返回装修小圈</el-button>
      </el-empty>
    </div>

    <!-- 加载失败可重试 -->
    <div v-else-if="loadError" class="card state-box">
      <el-empty description="帖子加载失败">
        <el-button type="primary" plain @click="load">重新加载</el-button>
      </el-empty>
    </div>

    <template v-else-if="post">
      <article class="card">
        <header class="post-head">
          <el-avatar
            :size="44"
            :src="post.authorAvatar || ''"
            class="post-avatar"
            role="link"
            tabindex="0"
            @click="openAuthor"
            @keyup.enter="openAuthor"
          >
            {{ (post.authorName || '?').charAt(0) }}
          </el-avatar>
          <div
            class="post-author"
            role="link"
            tabindex="0"
            @click="openAuthor"
            @keyup.enter="openAuthor"
          >
            <div class="name">{{ post.authorName }}</div>
            <time class="time">{{ formatTime(post.createdAt) }}</time>
          </div>
        </header>

        <p v-if="post.content" class="post-content">{{ post.content }}</p>

        <div
          v-if="visibleImages.length"
          class="post-images"
          :class="{ single: visibleImages.length === 1 }"
        >
          <img
            v-for="(img, i) in post.images"
            :key="img + i"
            v-show="!brokenImages.has(img)"
            :src="img"
            class="post-img"
            alt=""
            loading="lazy"
            @error="brokenImages.add(img)"
          />
        </div>

        <footer class="post-actions">
          <button
            type="button"
            class="action-btn"
            :class="{ liked: post.likedByMe }"
            @click="onLike"
          >
            <span aria-hidden="true">{{ post.likedByMe ? '❤️' : '🤍' }}</span>
            <span>觉得赞</span>
            <span class="count">{{ post.likeCount || 0 }}</span>
          </button>
          <span class="action-count">💬 评论 {{ post.commentCount || 0 }}</span>
        </footer>
      </article>

      <section class="card">
        <h3 class="card-title">评论</h3>
        <PostComments :post-id="post.id" @count-change="onCommentCountChange" />
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import { getPost, toggleLike, deletePost } from '../api/post'
import PostComments from '../components/PostComments.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 当前帖子详情；null 表示尚未加载成功 */
const post = ref(null)
const loading = ref(false)
const loadError = ref(false)
/** 帖子不存在或已删除（业务码 404），与网络失败区分展示 */
const notFound = ref(false)
const deleting = ref(false)
/** 加载失败的图片 URL，命中即隐藏 */
const brokenImages = ref(new Set())

/** 仅作者可见删除入口 */
const canDelete = computed(
  () => !!post.value && post.value.userId === userStore.userInfo?.id
)

/** 过滤裂图后的图片列表，用于空图集判断与单图布局 */
const visibleImages = computed(() => {
  const list = post.value?.images || []
  return list.filter((url) => url && !brokenImages.value.has(url))
})

onMounted(async () => {
  userStore.userInfo ?? (await userStore.fetchMe())
  await load()
})

/** 拉取帖子详情：404 进「不存在」态，其余错误进可重试态 */
async function load() {
  loading.value = true
  loadError.value = false
  notFound.value = false
  brokenImages.value = new Set()
  try {
    post.value = await getPost(route.params.id)
  } catch (e) {
    post.value = null
    if (e?.code === 404) {
      notFound.value = true
    } else {
      loadError.value = true
    }
  } finally {
    loading.value = false
  }
}

/** 帖子点赞：防连点 + 乐观更新 + 服务端字段校验 + 失败回滚 */
async function onLike() {
  const p = post.value
  if (!p || p._liking) return
  const prevLiked = !!p.likedByMe
  const prevCount = Number.isInteger(p.likeCount) ? p.likeCount : 0
  const nextLiked = !prevLiked
  p._liking = true
  p.likedByMe = nextLiked
  p.likeCount = Math.max(0, prevCount + (nextLiked ? 1 : -1))
  try {
    const res = await toggleLike(p.id)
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

/** 删除帖子：二次确认后回列表，失败不跳转 */
async function onDeletePost() {
  try {
    await ElMessageBox.confirm('确定删除这条动态吗？删除后不可恢复。', '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  deleting.value = true
  try {
    await deletePost(post.value.id)
    ElMessage.success('已删除')
    router.replace('/community')
  } catch {
    // 请求层已提示
  } finally {
    deleting.value = false
  }
}

/** 子组件评论增删后同步评论数，保证与评论区一致 */
function onCommentCountChange(delta) {
  if (!post.value) return
  post.value.commentCount = Math.max(0, (post.value.commentCount || 0) + delta)
}

function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

function goBack() {
  router.push('/community')
}

/** 点击作者头像/昵称进入作者公开主页 */
function openAuthor() {
  if (post.value?.userId) router.push(`/users/${post.value.userId}`)
}
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-2);
  display: flex;
  flex-direction: column;
  gap: var(--hd-space-2);
}
.page-header {
  padding: var(--hd-space-1) 0 0;
}
.title {
  font-size: var(--hd-text-h3);
  font-weight: var(--hd-font-weight-medium);
}
.card {
  border: var(--hd-hairline);
  border-radius: var(--hd-radius-base);
  background: var(--hd-paper);
  padding: var(--hd-space-2);
}
.card-title {
  margin: 0 0 var(--hd-space-1);
  font-size: var(--hd-text-h3);
  line-height: var(--hd-text-h3-line);
  font-weight: var(--hd-font-weight-medium);
}
.post-head {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
}
.post-avatar {
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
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
.post-content {
  margin: var(--hd-space-2) 0 0;
  font-size: var(--hd-text-body);
  line-height: var(--hd-text-body-line);
  white-space: pre-wrap;
  word-break: break-word;
}
.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  margin-top: var(--hd-space-2);
}
.post-images.single {
  grid-template-columns: minmax(0, 320px);
}
.post-img {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: var(--hd-radius-base);
}
.post-actions {
  display: flex;
  align-items: center;
  gap: var(--hd-space-2);
  margin-top: var(--hd-space-2);
  padding-top: var(--hd-space-1);
  border-top: var(--hd-hairline);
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
  transition: background-color var(--hd-duration-fast) ease-out,
    color var(--hd-duration-fast) ease-out;
}
.action-btn:hover {
  background: var(--hd-neutral-100);
}
.action-btn.liked {
  color: var(--hd-danger);
}
.action-count {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
}
.count {
  font-variant-numeric: tabular-nums;
}
.state-box {
  padding: var(--hd-space-4) 0;
}
</style>
