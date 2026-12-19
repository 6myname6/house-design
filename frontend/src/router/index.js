import { createRouter, createWebHistory } from 'vue-router'
import { getToken, isTokenValid, removeToken } from '../utils/storage'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login.vue'),
    meta: { public: true, hideTab: true } // 游客态：无导航
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('../views/Register.vue'),
    meta: { public: true, hideTab: true }
  },
  {
    path: '/',
    redirect: '/projects' // Tab 1「首页」为默认落地页
  },
  {
    path: '/projects',
    name: 'Home',
    component: () => import('../views/Home.vue')
  },
  {
    path: '/projects/new',
    name: 'CreateProject',
    component: () => import('../views/CreateProject.vue') // 二级页：显示顶部导航
  },
  {
    path: '/projects/:id',
    name: 'ProjectDetail',
    component: () => import('../views/ProjectDetail.vue') // 二级页：显示顶部导航
  },
  {
    // 照片漫游独立全屏页：无侧边栏，由 Viewer3D 自行渲染返回入口
    path: '/viewer/:generationId',
    name: 'Viewer3D',
    component: () => import('../views/Viewer3D.vue'),
    meta: { hideTab: true }
  },
  {
    path: '/community',
    name: 'Community',
    component: () => import('../views/Community.vue')
  },
  {
    // 帖子详情二级页：从社区列表 / 我的发布进入，保留顶部导航
    path: '/posts/:id',
    name: 'PostDetail',
    component: () => import('../views/PostDetail.vue')
  },
  {
    // 用户公开主页二级页：展示资料、帖子、关注/粉丝，并可关注/发私信
    path: '/users/:id',
    name: 'UserProfile',
    component: () => import('../views/UserProfile.vue')
  },
  {
    // 消息页：三个子列表入口（系统通知 / 互动消息 / 新关注我的）+ 下方普通会话列表
    path: '/messages',
    name: 'Messages',
    component: () => import('../views/Messages.vue')
  },
  {
    // 系统通知子页（生成成功/失败）：必须注册在 /messages/:peerId 之前，避免被动态段吞掉
    path: '/messages/system',
    name: 'SystemNotifications',
    component: () => import('../views/SystemNotifications.vue')
  },
  {
    // 互动消息子页（帖子被赞/被评论/评论被回复）
    path: '/messages/interactions',
    name: 'InteractionNotifications',
    component: () => import('../views/InteractionNotifications.vue')
  },
  {
    // 新关注我的子页
    path: '/messages/follows',
    name: 'FollowNotifications',
    component: () => import('../views/FollowNotifications.vue')
  },
  {
    // 与指定好友的聊天页（二级页）
    path: '/messages/:peerId',
    name: 'Chat',
    component: () => import('../views/Chat.vue')
  },
  {
    // 我的好友列表（从「我的」页入口进入，原消息页好友 Tab 迁移）
    path: '/friends',
    name: 'Friends',
    component: () => import('../views/Friends.vue')
  },
  {
    path: '/ai-chat',
    name: 'AiChat',
    component: () => import('../views/AiChat.vue')
  },
  {
    // 知识库管理页：上传文档、查看入库状态、重建索引与删除
    path: '/knowledge',
    name: 'KnowledgeBase',
    component: () => import('../views/KnowledgeBase.vue')
  },
  {
    // 知识库文章详情页：展示文章完整正文与元信息
    path: '/knowledge/:id',
    name: 'KnowledgeDetail',
    component: () => import('../views/KnowledgeDetail.vue')
  },
  {
    path: '/profile',
    name: 'Profile',
    component: () => import('../views/Profile.vue')
  },
  {
    path: '/settings',
    name: 'Settings',
    component: () => import('../views/Settings.vue')
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 登录守卫：非公开页面必须携带「未过期」的 token，否则一律跳登录页
router.beforeEach((to) => {
  if (to.meta.public) {
    return true
  }
  const token = getToken()
  // 无 token，或 token 已过期/损坏：清掉残留凭证后跳登录（过期场景额外清理）
  if (!token || !isTokenValid(token)) {
    if (token) removeToken()
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router