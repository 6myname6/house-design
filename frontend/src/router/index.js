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
    // 消息中心：会话列表 + 好友列表
    path: '/messages',
    name: 'Messages',
    component: () => import('../views/Messages.vue')
  },
  {
    // 与指定好友的聊天页（二级页）
    path: '/messages/:peerId',
    name: 'Chat',
    component: () => import('../views/Chat.vue')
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