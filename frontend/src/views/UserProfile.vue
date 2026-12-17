<template>
  <div class="page">
    <header class="page-header">
      <el-page-header @back="goBack">
        <template #content>
          <span class="title">用户主页</span>
        </template>
      </el-page-header>
    </header>

    <!-- 加载骨架 -->
    <div v-if="loading" class="card">
      <el-skeleton animated :rows="5" />
    </div>

    <!-- 用户不存在 -->
    <div v-else-if="notFound" class="card state-box">
      <el-empty description="用户不存在">
        <el-button type="primary" plain @click="goBack">返回</el-button>
      </el-empty>
    </div>

    <!-- 加载失败可重试 -->
    <div v-else-if="loadError" class="card state-box">
      <el-empty description="用户主页加载失败">
        <el-button type="primary" plain @click="reload">重新加载</el-button>
      </el-empty>
    </div>

    <template v-else-if="profile">
      <!-- 资料卡 -->
      <section class="card profile-card">
        <el-avatar :size="64" :src="profile.avatar || ''" class="avatar">
          {{ (profile.nickname || '?').charAt(0) }}
        </el-avatar>
        <div class="profile-main">
          <div class="profile-name-row">
            <h2 class="profile-name">{{ profile.nickname || '未命名用户' }}</h2>
            <span v-if="profile.friend" class="badge-friend">好友</span>
            <span v-if="profile.self" class="badge-self">我</span>
          </div>
          <div class="profile-stats">
            <span class="stat"><b class="num">{{ profile.postCount ?? 0 }}</b> 帖子</span>
            <span class="stat"><b class="num">{{ profile.followingCount ?? 0 }}</b> 关注</span>
            <span class="stat"><b class="num">{{ profile.followerCount ?? 0 }}</b> 粉丝</span>
          </div>
        </div>
        <div v-if="!profile.self" class="profile-actions">
          <el-button v-if="profile.friend" type="primary" @click="openChat">发私信</el-button>
          <el-button
            :type="profile.following ? 'default' : 'primary'"
            :plain="profile.following"
            :loading="actionBusy"
            @click="onToggleFollow"
          >
            {{ profile.following ? '已关注' : '关注' }}
          </el-button>
        </div>
      </section>

      <!-- 页签：帖子 / 关注 / 粉丝（关注与粉丝列表仅本人主页展示，他人主页只展示帖子） -->
      <div class="tabs" role="tablist">
        <button
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'posts' }"
          @click="activeTab = 'posts'"
        >
          帖子 {{ profile.postCount ?? 0 }}
        </button>
        <button
          v-if="profile.self"
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'following' }"
          @click="activeTab = 'following'"
        >
          关注 {{ profile.followingCount ?? 0 }}
        </button>
        <button
          v-if="profile.self"
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'followers' }"
          @click="activeTab = 'followers'"
        >
          粉丝 {{ profile.followerCount ?? 0 }}
        </button>
      </div>

      <!-- 帖子列表 -->
      <template v-if="activeTab === 'posts'">
        <div v-if="postsLoading" class="card">
          <el-skeleton animated :rows="4" />
        </div>
        <div v-else-if="postsError" class="card state-box">
          <el-empty description="帖子加载失败">
            <el-button type="primary" plain @click="loadPosts(1)">重新加载</el-button>
          </el-empty>
        </div>
        <div v-else-if="posts.length === 0" class="card state-box">
          <el-empty description="还没有发布过帖子" :image-size="80" />
        </div>
        <template v-else>
          <article v-for="p in posts" :key="p.id" class="card post-card">
            <header class="post-head">
              <el-avatar :size="36" :src="p.authorAvatar || ''" class="post-avatar">
                {{ (p.authorName || '?').charAt(0) }}
              </el-avatar>
              <div class="post-author">
                <div class="name">{{ p.authorName }}</div>
                <time class="time">{{ formatTime(p.createdAt) }}</time>
              </div>
            </header>

            <div
              class="post-body"
              role="link"
              tabindex="0"
              @click="openPost(p)"
              @keyup.enter="openPost(p)"
            >
              <p v-if="p.content" class="post-content">{{ p.content }}</p>
              <div
                v-if="visibleImages(p.images).length"
                class="post-images"
                :class="{ single: visibleImages(p.images).length === 1 }"
              >
                <img
                  v-for="(img, i) in p.images"
                  :key="img + i"
                  v-show="!brokenImages.has(img)"
                  :src="img"
                  class="post-img"
                  alt=""
                  loading="lazy"
                  @error="brokenImages.add(img)"
                />
              </div>
            </div>

            <footer class="post-actions">
              <span class="action-count">👍 {{ p.likeCount || 0 }}</span>
              <span class="action-count">💬 {{ p.commentCount || 0 }}</span>
            </footer>
          </article>

          <div v-if="postsTotal > pageSize" class="pagination">
            <el-pagination
              background
              layout="prev, pager, next, total"
              :total="postsTotal"
              :page-size="pageSize"
              :current-page="postsPage"
              @current-change="loadPosts"
            />
          </div>
        </template>
      </template>

      <!-- 关注 / 粉丝列表 -->
      <template v-else>
        <div v-if="currentRelation.loading" class="card">
          <el-skeleton animated :rows="4" />
        </div>
        <div v-else-if="currentRelation.error" class="card state-box">
          <el-empty :description="relationEmptyText + '加载失败'">
            <el-button type="primary" plain @click="loadRelations(activeTab, 1)">重新加载</el-button>
          </el-empty>
        </div>
        <div v-else-if="currentRelation.records.length === 0" class="card state-box">
          <el-empty :description="relationEmptyText" :image-size="80" />
        </div>
        <template v-else>
          <ul class="relation-list card">
            <li
              v-for="u in currentRelation.records"
              :key="u.id"
              class="relation-item"
              role="link"
              tabindex="0"
              @click="openUser(u)"
              @keyup.enter="openUser(u)"
            >
              <el-avatar :size="40" :src="u.avatar || ''" class="relation-avatar">
                {{ (u.nickname || '?').charAt(0) }}
              </el-avatar>
              <div class="relation-info">
                <span class="relation-name">{{ u.nickname || '未命名用户' }}</span>
                <span v-if="u.friend" class="badge-friend">好友</span>
              </div>
              <button
                v-if="u.id !== userStore.userInfo?.id"
                type="button"
                class="follow-btn"
                :class="{ following: u.following }"
                :disabled="u._busy"
                @click.stop="onToggleItemFollow(u)"
              >
                {{ u.following ? '已关注' : '关注' }}
              </button>
            </li>
          </ul>

          <div v-if="currentRelation.total > pageSize" class="pagination">
            <el-pagination
              background
              layout="prev, pager, next, total"
              :total="currentRelation.total"
              :page-size="pageSize"
              :current-page="currentRelation.pageNum"
              @current-change="(page) => loadRelations(activeTab, page)"
            />
          </div>
        </template>
      </template>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import {
  followUser,
  getUserProfile,
  listFollowers,
  listFollowing,
  listUserPosts,
  unfollowUser
} from '../api/social'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/** 每页条数（与项目分页约定一致，最大 50） */
const pageSize = 20

/** 合法页签：帖子 / 关注 / 粉丝 */
const TABS = ['posts', 'following', 'followers']

/** 目标用户公开主页数据 */
const profile = ref(null)
/** 主页加载中 */
const loading = ref(false)
/** 主页加载失败（非 404） */
const loadError = ref(false)
/** 用户不存在（业务码 404） */
const notFound = ref(false)
/** 关注/取关请求进行中，防连点 */
const actionBusy = ref(false)

/** 从地址栏 query.tab 解析初始页签 */
function resolveTab() {
  return TABS.includes(route.query.tab) ? route.query.tab : 'posts'
}

/** 当前页签 */
const activeTab = ref(resolveTab())

/* ---- 帖子列表状态 ---- */
const posts = ref([])
const postsLoading = ref(false)
const postsError = ref(false)
const postsLoaded = ref(false)
const postsTotal = ref(0)
const postsPage = ref(1)
/** 加载失败的图片 URL 集合，命中即隐藏 */
const brokenImages = ref(new Set())

/** 生成一份空的关系列表状态（关注 / 粉丝共用结构） */
function emptyRelation() {
  return { records: [], total: 0, pageNum: 1, loading: false, error: false, loaded: false }
}

/** 关注列表与粉丝列表状态 */
const relationLists = reactive({
  following: emptyRelation(),
  followers: emptyRelation()
})

/** 当前页签对应的关系列表 */
const currentRelation = computed(() => relationLists[activeTab.value])
/** 关系列表空态文案 */
const relationEmptyText = computed(() =>
  activeTab.value === 'following' ? '还没有关注任何人' : '还没有粉丝'
)

/** 过滤裂图后的图片列表，用于空图集判断与单图布局 */
function visibleImages(images) {
  if (!images || !images.length) return []
  return images.filter((u) => u && !brokenImages.value.has(u))
}

/** 格式化时间：yyyy-MM-dd HH:mm */
function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

/** 清空上一个用户的数据，避免切换主页时串数据 */
function resetData() {
  profile.value = null
  notFound.value = false
  loadError.value = false
  posts.value = []
  postsTotal.value = 0
  postsPage.value = 1
  postsLoaded.value = false
  postsError.value = false
  brokenImages.value = new Set()
  relationLists.following = emptyRelation()
  relationLists.followers = emptyRelation()
}

/** 加载公开主页；404 进入「用户不存在」态，其余错误进入可重试态 */
async function loadProfile() {
  const id = route.params.id
  if (!id) return
  loading.value = true
  loadError.value = false
  notFound.value = false
  try {
    profile.value = await getUserProfile(id)
  } catch (e) {
    profile.value = null
    if (e?.code === 404) {
      notFound.value = true
    } else {
      loadError.value = true
    }
  } finally {
    loading.value = false
  }
  // 关注/粉丝列表仅本人主页展示：他人主页若带 tab 参数，回落到帖子页签
  if (profile.value && !profile.value.self && activeTab.value !== 'posts') {
    activeTab.value = 'posts'
  }
  if (profile.value) await ensureTabLoaded(activeTab.value)
}

/** 当前页签数据未加载时按需加载（关注/粉丝列表仅本人主页可见） */
async function ensureTabLoaded(tab) {
  if (!profile.value) return
  if (tab === 'posts') {
    if (!postsLoaded.value && !postsLoading.value) await loadPosts(1)
    return
  }
  if (!profile.value.self) return
  const list = relationLists[tab]
  if (!list.loaded && !list.loading) await loadRelations(tab, 1)
}

/** 加载指定用户的帖子分页 */
async function loadPosts(page = 1) {
  if (postsLoading.value) return
  postsLoading.value = true
  postsError.value = false
  brokenImages.value = new Set()
  try {
    const res = await listUserPosts(route.params.id, page, pageSize)
    posts.value = res?.records || []
    postsTotal.value = res?.total || 0
    postsPage.value = page
    postsLoaded.value = true
  } catch {
    postsError.value = true
  } finally {
    postsLoading.value = false
  }
}

/** 加载关注/粉丝列表分页 */
async function loadRelations(tab, page = 1) {
  const list = relationLists[tab]
  if (list.loading) return
  list.loading = true
  list.error = false
  try {
    const fetcher = tab === 'following' ? listFollowing : listFollowers
    const res = await fetcher(route.params.id, page, pageSize)
    list.records = res?.records || []
    list.total = res?.total || 0
    list.pageNum = page
    list.loaded = true
  } catch {
    list.error = true
  } finally {
    list.loading = false
  }
}

/** 关注/取消关注当前主页用户；取消关注前二次确认（好友会一并解除） */
async function onToggleFollow() {
  const p = profile.value
  if (!p || p.self || actionBusy.value) return
  if (p.following) {
    try {
      await ElMessageBox.confirm(
        p.friend ? '取消关注后，你们的好友关系也会自动解除，确定取消关注吗？' : '确定取消关注吗？',
        '取消关注',
        { type: 'warning', confirmButtonText: '取消关注', cancelButtonText: '再想想' }
      )
    } catch {
      return
    }
  }
  actionBusy.value = true
  try {
    const res = p.following ? await unfollowUser(p.id) : await followUser(p.id)
    if (res && typeof res.following === 'boolean') {
      p.following = res.following
      p.friend = !!res.friend
      if (Number.isInteger(res.followerCount)) p.followerCount = res.followerCount
      // 对方原本已关注我时，本次关注即形成互关 → 自动成为好友
      if (res.following && p.followedBy) p.friend = true
      if (!res.following) p.friend = false
    }
    ElMessage.success(
      p.following ? (p.friend ? '已关注，你们已成为好友' : '已关注') : '已取消关注'
    )
    // 关注状态变化会影响关系列表里的 following/friend 标记，失效后按需重拉
    relationLists.following.loaded = false
    relationLists.followers.loaded = false
    if (activeTab.value !== 'posts') await loadRelations(activeTab.value, 1)
  } finally {
    actionBusy.value = false
  }
}

/** 关系列表内快捷关注/取消关注 */
async function onToggleItemFollow(item) {
  if (!item || item._busy) return
  if (item.following) {
    try {
      await ElMessageBox.confirm('确定取消关注吗？', '取消关注', {
        type: 'warning',
        confirmButtonText: '取消关注',
        cancelButtonText: '再想想'
      })
    } catch {
      return
    }
  }
  item._busy = true
  try {
    const res = item.following ? await unfollowUser(item.id) : await followUser(item.id)
    if (res && typeof res.following === 'boolean') {
      item.following = res.following
      item.friend = !!res.friend
    } else {
      item.following = !item.following
      if (!item.following) item.friend = false
    }
    ElMessage.success(item.following ? '已关注' : '已取消关注')
  } finally {
    item._busy = false
  }
}

/** 跳转帖子详情 */
function openPost(p) {
  router.push(`/posts/${p.id}`)
}

/** 跳转关系列表中的用户主页（点击当前页用户时不重复跳转） */
function openUser(u) {
  if (!u?.id || String(u.id) === String(route.params.id)) return
  router.push(`/users/${u.id}`)
}

/** 进入与好友的私信会话 */
function openChat() {
  if (profile.value?.friend) router.push(`/messages/${profile.value.id}`)
}

/** 失败重试：清空状态后重新加载 */
function reload() {
  resetData()
  loadProfile()
}

/** 返回上一页，无历史时回社区 */
function goBack() {
  if (window.history.length > 1) router.back()
  else router.push('/community')
}

// 路由参数变化（从一个用户主页跳到另一个）时重置并重载
watch(
  () => route.params.id,
  async (id, oldId) => {
    if (!id || id === oldId) return
    activeTab.value = resolveTab()
    resetData()
    await loadProfile()
  }
)

// 地址栏 query.tab 变化时切换页签（关注/粉丝页签仅本人主页可进入）
watch(
  () => route.query.tab,
  (tab) => {
    if (TABS.includes(tab) && tab !== activeTab.value && (tab === 'posts' || profile.value?.self)) {
      activeTab.value = tab
    }
  }
)

// 页签切换时按需加载对应数据
watch(activeTab, (tab) => {
  ensureTabLoaded(tab)
})

onMounted(async () => {
  userStore.userInfo ?? (await userStore.fetchMe())
  await loadProfile()
})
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

/* 资料卡 */
.profile-card {
  display: flex;
  align-items: center;
  gap: var(--hd-space-2);
  flex-wrap: wrap;
}
.avatar {
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
  font-family: var(--hd-font-display);
}
.profile-main {
  flex: 1;
  min-width: 180px;
}
.profile-name-row {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
  flex-wrap: wrap;
}
.profile-name {
  margin: 0;
  font-family: var(--hd-font-display);
  font-size: var(--hd-text-h2);
  line-height: var(--hd-text-h2-line);
  font-weight: var(--hd-font-weight-regular);
}
.badge-friend,
.badge-self {
  display: inline-block;
  padding: 1px 6px;
  border: var(--hd-hairline-strong);
  border-radius: var(--hd-radius-base);
  font-size: var(--hd-text-overline);
  line-height: var(--hd-text-overline-line);
  letter-spacing: 0.08em;
}
.badge-friend {
  color: var(--hd-primary-700);
}
.badge-self {
  color: var(--hd-neutral-500);
}
.profile-stats {
  display: flex;
  gap: var(--hd-space-2);
  margin-top: 6px;
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
}
.stat .num {
  margin-right: 2px;
  color: var(--hd-ink);
  font-family: var(--hd-font-mono);
  font-weight: var(--hd-font-weight-medium);
  font-variant-numeric: tabular-nums;
}
.profile-actions {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
}

/* 页签 */
.tabs {
  display: flex;
  gap: var(--hd-space-2);
  border-bottom: var(--hd-hairline);
}
.tab-btn {
  border: none;
  border-bottom: 2px solid transparent;
  background: none;
  padding: 8px 2px;
  margin-bottom: -1px;
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-body);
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

/* 帖子卡片 */
.post-card {
  padding: var(--hd-space-2);
}
.post-head {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
}
.post-avatar {
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
}
.name {
  font-weight: var(--hd-font-weight-medium);
}
.time {
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-overline);
}
.post-body {
  cursor: pointer;
}
.post-content {
  margin: var(--hd-space-1) 0;
  white-space: pre-wrap;
  word-break: break-word;
}
.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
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
  gap: var(--hd-space-2);
  margin-top: var(--hd-space-1);
  padding-top: var(--hd-space-1);
  border-top: var(--hd-hairline);
}
.action-count {
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-caption);
  font-variant-numeric: tabular-nums;
}

/* 关注 / 粉丝列表 */
.relation-list {
  list-style: none;
  padding: 0;
}
.relation-item {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
  padding: 10px var(--hd-space-1);
  border-bottom: var(--hd-hairline);
  cursor: pointer;
}
.relation-item:last-child {
  border-bottom: none;
}
.relation-avatar {
  flex-shrink: 0;
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
}
.relation-info {
  flex: 1;
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
  min-width: 0;
}
.relation-name {
  font-weight: var(--hd-font-weight-medium);
}
.follow-btn {
  border: 1px solid var(--hd-primary-600);
  border-radius: var(--hd-radius-base);
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
  padding: 4px 12px;
  font-size: var(--hd-text-caption);
  cursor: pointer;
  transition: background-color var(--hd-duration-fast) ease-out,
    color var(--hd-duration-fast) ease-out,
    border-color var(--hd-duration-fast) ease-out;
}
.follow-btn.following {
  background: transparent;
  color: var(--hd-neutral-500);
  border-color: var(--hd-neutral-300);
}
.follow-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.pagination {
  display: flex;
  justify-content: center;
  padding: var(--hd-space-1) 0;
}
.state-box {
  padding: var(--hd-space-4) 0;
}
</style>
