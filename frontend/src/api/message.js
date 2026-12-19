import request from './request'

// 会话列表（分页，按最后一条消息时间倒序）
export function listConversations(pageNum = 1, pageSize = 20) {
  return request.get('/api/conversations', { params: { pageNum, pageSize } })
}

// 与指定用户的会话详情（pageNum=1 为最新一页，页内按时间正序；打开即清零本人未读）
export function getConversation(peerId, pageNum = 1, pageSize = 30) {
  return request.get(`/api/conversations/${peerId}`, { params: { pageNum, pageSize } })
}

// 发送私信（仅好友可发；首次发送自动创建会话）
export function sendMessage(peerId, content) {
  return request.post(`/api/conversations/${peerId}/messages`, { content })
}

// 未读汇总：关注通知未读 + 关注动态未读新帖数 + 私信未读总数（供导航红点与消息角标轮询）
export function getNotificationSummary() {
  return request.get('/api/notifications/summary')
}

// 关注通知列表（关注了我的用户，分页；请求即批量置已读，followUnread 清零）
export function listFollowNotifications(pageNum = 1, pageSize = 20) {
  return request.get('/api/notifications/follows', { params: { pageNum, pageSize } })
}

// 系统通知列表（生成成功/失败通知，分页；请求即批量置已读，systemUnread 清零）
export function listSystemNotifications(pageNum = 1, pageSize = 20) {
  return request.get('/api/notifications/system', { params: { pageNum, pageSize } })
}

// 互动消息列表（帖子被赞/被评论/评论被回复，分页；请求即批量置已读，interactionUnread 清零）
export function listInteractionNotifications(pageNum = 1, pageSize = 20) {
  return request.get('/api/notifications/interactions', { params: { pageNum, pageSize } })
}
