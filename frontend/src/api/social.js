import request from './request'

// 用户公开主页：昵称/头像、帖子数、关注数、粉丝数及与当前用户的关系状态
export function getUserProfile(userId) {
  return request.get(`/api/users/${userId}`)
}

// 关注用户（幂等；重复关注不产生重复记录）
export function followUser(userId) {
  return request.post(`/api/users/${userId}/follow`)
}

// 取消关注用户（幂等；双方互关时好友关系自动解除）
export function unfollowUser(userId) {
  return request.delete(`/api/users/${userId}/follow`)
}

// 粉丝列表（分页）
export function listFollowers(userId, pageNum = 1, pageSize = 20) {
  return request.get(`/api/users/${userId}/followers`, { params: { pageNum, pageSize } })
}

// 关注列表（分页）
export function listFollowing(userId, pageNum = 1, pageSize = 20) {
  return request.get(`/api/users/${userId}/following`, { params: { pageNum, pageSize } })
}

// 指定用户的公开帖子列表（分页，按发布时间倒序）
export function listUserPosts(userId, pageNum = 1, pageSize = 20) {
  return request.get(`/api/users/${userId}/posts`, { params: { pageNum, pageSize } })
}

// 我的好友列表（分页；互关好友，附带私信未读数与最后一条消息摘要）
export function listFriends(pageNum = 1, pageSize = 20) {
  return request.get('/api/users/me/friends', { params: { pageNum, pageSize } })
}
