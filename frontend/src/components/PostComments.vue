<template>
  <div class="post-comments">
    <!-- 加载 / 失败 / 空态 -->
    <div v-if="loading" class="hint">评论加载中…</div>
    <div v-else-if="error" class="hint">
      评论加载失败
      <el-button size="small" plain @click="loadComments">重新加载</el-button>
    </div>
    <template v-else>
      <div v-if="rows.length === 0" class="hint">还没有评论，来抢沙发～</div>

      <!-- 评论与回复：顶层评论后紧跟其回复，两级结构 -->
      <div
        v-for="row in rows"
        :key="row.comment.id"
        class="comment-item"
        :class="{ reply: row.reply }"
      >
        <el-avatar :size="28" :src="row.comment.authorAvatar || ''" class="comment-avatar">
          {{ (row.comment.authorName || '?').charAt(0) }}
        </el-avatar>
        <div class="comment-body">
          <div class="comment-meta">
            <span class="comment-author">{{ row.comment.authorName }}</span>
            <span v-if="row.comment.replyToName" class="comment-reply-to">回复 {{ row.comment.replyToName }}</span>
            <time class="comment-time">{{ formatTime(row.comment.createdAt) }}</time>
          </div>
          <div v-if="row.comment.content" class="comment-text">{{ row.comment.content }}</div>
          <div v-if="visibleImages(row.comment.images).length" class="comment-images">
            <img
              v-for="(img, i) in row.comment.images"
              :key="img + i"
              v-show="!brokenImages.has(img)"
              :src="img"
              class="comment-img"
              alt=""
              loading="lazy"
              @error="brokenImages.add(img)"
            />
          </div>
          <div class="comment-ops">
            <button
              type="button"
              class="op-btn"
              :class="{ liked: row.comment.likedByMe }"
              @click="onLike(row.comment)"
            >
              赞 {{ row.comment.likeCount || 0 }}
            </button>
            <button type="button" class="op-btn" @click="startReply(row.comment)">回复</button>
            <button
              v-if="isMine(row.comment)"
              type="button"
              class="op-btn danger"
              @click="onDelete(row.comment)"
            >
              删除
            </button>
          </div>
        </div>
      </div>
    </template>

    <!-- 评论输入：支持选图与指定回复对象 -->
    <div class="comment-input">
      <div v-if="images.length" class="sel-imgs">
        <div v-for="(img, i) in images" :key="img + i" class="sel-img">
          <img :src="img" alt="" />
          <button type="button" class="del" aria-label="移除图片" @click="images.splice(i, 1)">×</button>
        </div>
      </div>
      <div class="input-row">
        <label class="img-btn" :for="fileInputId" title="添加图片">
          <span aria-hidden="true">🖼️</span>
        </label>
        <input
          :id="fileInputId"
          type="file"
          class="file-hide"
          accept=".jpg,.jpeg,.png,.gif,.webp"
          multiple
          @change="onAddImages"
        />
        <el-input
          v-model="text"
          :placeholder="replyTarget ? `回复 ${replyTarget.authorName}：` : '写下你的评论…'"
          @keyup.enter="submit"
        />
        <el-button v-if="replyTarget" @click="cancelReply">取消回复</el-button>
        <el-button type="primary" :loading="sending" @click="submit">发送</el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, useId } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import {
  listComments,
  createComment,
  replyComment,
  toggleCommentLike,
  deleteComment
} from '../api/post'
import { uploadFile } from '../api/file'

const props = defineProps({
  /** 帖子 ID，组件挂载后据此拉取评论列表 */
  postId: { type: [Number, String], required: true }
})
/** count-change: 评论总数变化量（+1 新增，-n 删除），由父组件同步到帖子的 commentCount */
const emit = defineEmits(['count-change'])

const userStore = useUserStore()
const fileInputId = `comment-image-${useId()}`

/** 评论列表（含顶层评论与回复，后端按 ID 升序返回） */
const comments = ref([])
const loading = ref(false)
const error = ref(false)
const text = ref('')
const images = ref([])
const sending = ref(false)
/** 正在回复的评论，null 表示发表顶层评论 */
const replyTarget = ref(null)
/** 加载失败的图片 URL 集合，命中即隐藏，避免破图 */
const brokenImages = ref(new Set())

/** 把扁平评论整理为「顶层评论 + 其回复」的展示行序列 */
const rows = computed(() => {
  const tops = comments.value.filter((c) => !c.parentId)
  const repliesByParent = new Map()
  for (const c of comments.value) {
    if (!c.parentId) continue
    const list = repliesByParent.get(c.parentId) || []
    list.push(c)
    repliesByParent.set(c.parentId, list)
  }
  const out = []
  for (const top of tops) {
    out.push({ comment: top, reply: false })
    for (const child of repliesByParent.get(top.id) || []) {
      out.push({ comment: child, reply: true })
    }
  }
  return out
})

onMounted(loadComments)

/** 拉取评论列表；失败时进入可重试错误态，不阻塞帖子主体展示 */
async function loadComments() {
  loading.value = true
  error.value = false
  try {
    comments.value = (await listComments(props.postId)) || []
  } catch {
    error.value = true
  } finally {
    loading.value = false
  }
}

/** 仅在新增/删除后静默刷新，不切回骨架态，避免列表闪烁 */
async function refresh() {
  comments.value = (await listComments(props.postId)) || []
  error.value = false
}

/** 过滤已裂图，供模板判断是否渲染图集 */
function visibleImages(list) {
  if (!list || !list.length) return []
  return list.filter((url) => url && !brokenImages.value.has(url))
}

function formatTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

function isMine(comment) {
  return comment.userId === userStore.userInfo?.id
}

function startReply(comment) {
  replyTarget.value = comment
}

function cancelReply() {
  replyTarget.value = null
}

/** 评论附件：选中即上传拿到 URL，最多 9 张，非白名单格式直接过滤 */
async function onAddImages(e) {
  const files = Array.from(e.target.files || [])
  const ALLOWED = ['jpg', 'jpeg', 'png', 'gif', 'webp']
  const left = files.slice(0, 9 - images.value.length)
  if (left.some((f) => !ALLOWED.includes((f.name.split('.').pop() || '').toLowerCase()))) {
    ElMessage.error('仅支持 jpg/jpeg/png/gif/webp 格式')
  }
  for (const f of left.filter((x) => ALLOWED.includes((x.name.split('.').pop() || '').toLowerCase()))) {
    images.value.push(await uploadFile(f))
  }
  e.target.value = ''
}

/** 提交评论或回复：内容与图片至少一项，成功后刷新列表并通知父级计数 +1 */
async function submit() {
  const content = text.value.trim()
  if (!content && images.value.length === 0) return ElMessage.warning('请输入评论内容')
  sending.value = true
  try {
    const data = { content, images: [...images.value] }
    if (replyTarget.value) {
      await replyComment(replyTarget.value.id, data)
    } else {
      await createComment(props.postId, data)
    }
    await refresh()
    emit('count-change', 1)
    text.value = ''
    images.value = []
    replyTarget.value = null
  } catch {
    // 请求层已提示，保留输入内容方便重试
  } finally {
    sending.value = false
  }
}

/** 评论点赞：防连点 + 乐观更新 + 服务端字段校验 + 失败回滚 */
async function onLike(comment) {
  if (comment._liking) return
  const prevLiked = !!comment.likedByMe
  const prevCount = Number.isInteger(comment.likeCount) ? comment.likeCount : 0
  const nextLiked = !prevLiked
  comment._liking = true
  comment.likedByMe = nextLiked
  comment.likeCount = Math.max(0, prevCount + (nextLiked ? 1 : -1))
  try {
    const res = await toggleCommentLike(comment.id)
    if (res && typeof res.liked === 'boolean') {
      comment.likedByMe = res.liked
      comment.likeCount = Number.isInteger(res.likeCount)
        ? res.likeCount
        : Math.max(0, prevCount + (res.liked ? 1 : -1))
    }
  } catch {
    comment.likedByMe = prevLiked
    comment.likeCount = prevCount
  } finally {
    comment._liking = false
  }
}

/** 删除评论：顶层评论会连带删除其回复，计数按实际删除条数回减 */
async function onDelete(comment) {
  const isTop = !comment.parentId
  const removed = isTop
    ? 1 + comments.value.filter((c) => c.parentId === comment.id).length
    : 1
  try {
    await ElMessageBox.confirm(
      isTop && removed > 1 ? `删除后，该评论下的 ${removed - 1} 条回复也会一并删除。` : '确定删除这条评论吗？',
      '删除确认',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await deleteComment(comment.id)
    await refresh()
    emit('count-change', -removed)
    if (replyTarget.value?.id === comment.id) replyTarget.value = null
    ElMessage.success('已删除')
  } catch {
    // 请求层已提示
  }
}
</script>

<style scoped>
.post-comments {
  display: flex;
  flex-direction: column;
}
.hint {
  display: flex;
  align-items: center;
  gap: var(--hd-space-1);
  padding: var(--hd-space-2);
  justify-content: center;
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-caption);
}
.comment-item {
  display: flex;
  gap: 8px;
  padding: var(--hd-space-1) 0;
  border-top: var(--hd-hairline);
}
.comment-item.reply {
  padding-left: var(--hd-space-5);
}
.comment-avatar {
  flex-shrink: 0;
  background: var(--hd-primary-600);
  color: var(--hd-on-primary);
}
.comment-body {
  flex: 1;
  min-width: 0;
}
.comment-meta {
  display: flex;
  align-items: baseline;
  gap: 6px;
}
.comment-author {
  font-weight: var(--hd-font-weight-medium);
  font-size: var(--hd-text-caption);
}
.comment-reply-to,
.comment-time {
  color: var(--hd-neutral-400);
  font-size: var(--hd-text-overline);
}
.comment-text {
  margin-top: 2px;
  word-break: break-word;
  white-space: pre-wrap;
}
.comment-images {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
.comment-img {
  width: 72px;
  height: 72px;
  object-fit: cover;
  border-radius: var(--hd-radius-base);
}
.comment-ops {
  display: flex;
  gap: var(--hd-space-2);
  margin-top: 2px;
}
.op-btn {
  border: none;
  background: none;
  padding: 0;
  color: var(--hd-neutral-500);
  font-size: var(--hd-text-overline);
  cursor: pointer;
  user-select: none;
}
.op-btn:hover {
  color: var(--hd-primary-700);
}
.op-btn.liked,
.op-btn.danger {
  color: var(--hd-danger);
}
.comment-input {
  padding-top: var(--hd-space-2);
  margin-top: var(--hd-space-1);
  border-top: var(--hd-hairline);
}
.sel-imgs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 6px;
}
.sel-img {
  position: relative;
  width: 56px;
  height: 56px;
  border-radius: var(--hd-radius-base);
  overflow: hidden;
}
.sel-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.sel-img .del {
  position: absolute;
  top: 0;
  right: 0;
  width: 18px;
  height: 18px;
  min-height: 18px;
  border: none;
  border-radius: 0 0 0 var(--hd-radius-base);
  background: var(--hd-neutral-700);
  color: var(--hd-on-primary);
  font-size: 14px;
  line-height: 1;
  cursor: pointer;
}
.input-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.input-row .el-input {
  flex: 1;
}
.img-btn {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: var(--hd-hairline);
  border-radius: var(--hd-radius-base);
  background: var(--hd-paper);
  cursor: pointer;
  font-size: 16px;
}
.img-btn:hover {
  border-color: var(--hd-primary-200);
  background: var(--hd-primary-50);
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
