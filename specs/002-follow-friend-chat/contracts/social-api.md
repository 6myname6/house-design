# API Contracts: 关注、好友与好友私信

**Feature**: `002-follow-friend-chat` | **Date**: 2026-12-17

通用约定（沿用项目既有规范）：
- 除登录/注册外全部接口需 `Authorization: Bearer <token>`，未登录返回 HTTP 401。
- 业务成功：HTTP 200，`{ "code": 200, "message": "success", "data": ... }`。
- 业务失败：HTTP 200，`body.code` 非 200（如 400/404），`message` 为提示文案；不存在与越权统一 404。
- 分页参数 `pageNum`（默认 1，<1 修正为 1）、`pageSize`（默认 20，<1 修正为 20，>50 修正为 50）；分页响应 `PageResult<T> = { total, records: T[] }`。
- 时间字段为 `LocalDateTime`，JSON 形如 `"2026-12-17T10:30:00"`。

---

## 1. 用户公开主页

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/users/{userId}` |
| 鉴权 | 需要 |
| 描述 | 查询指定用户的公开主页信息与当前用户的关系状态 |

**请求参数**

路径参数：

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `userId` | Long | 是 | 目标用户 ID |

**响应数据**

`data` 结构（`UserProfileResponse`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Long | 用户 ID |
| `nickname` | String | 昵称 |
| `avatar` | String | 头像 URL，可为 null |
| `postCount` | Integer | 发布的帖子数 |
| `followerCount` | Integer | 粉丝数（关注该用户的人数） |
| `followingCount` | Integer | 该用户关注的人数 |
| `following` | Boolean | 当前用户是否已关注该用户 |
| `followedBy` | Boolean | 该用户是否已关注当前用户 |
| `friend` | Boolean | 是否好友（双向关注） |
| `self` | Boolean | 是否为当前登录用户本人 |

错误：目标用户不存在 → `code=404`，`message="用户不存在"`。

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 8,
    "nickname": "小满",
    "avatar": "https://example.cos.ap-guangzhou.myqcloud.com/avatars/a.png",
    "postCount": 3,
    "followerCount": 12,
    "followingCount": 5,
    "following": true,
    "followedBy": false,
    "friend": false,
    "self": false
  }
}
```

---

## 2. 关注用户

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `POST /api/users/{userId}/follow` |
| 鉴权 | 需要 |
| 描述 | 当前用户关注目标用户；重复关注幂等，返回最新状态；首次建立关注时目标用户收到一条未读关注通知 |

**请求参数**

路径参数：

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `userId` | Long | 是 | 被关注用户 ID |

无请求体。

**响应数据**

`data` 结构（`FollowStatusResponse`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `following` | Boolean | 当前用户是否已关注目标用户（本接口恒为 true） |
| `friend` | Boolean | 是否因互相关注成为好友 |
| `followerCount` | Integer | 目标用户最新粉丝数 |

错误：`userId` 为本人 → `code=400`，`message="不能关注自己"`；用户不存在 → `code=404`，`message="用户不存在"`。

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": { "following": true, "friend": false, "followerCount": 13 }
}
```

---

## 3. 取消关注用户

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `DELETE /api/users/{userId}/follow` |
| 鉴权 | 需要 |
| 描述 | 当前用户取消关注目标用户；未关注时幂等返回；互关状态解除则好友关系自动解除 |

**请求参数**

路径参数：

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `userId` | Long | 是 | 被取消关注的用户 ID |

无请求体。

**响应数据**

`data` 结构（`FollowStatusResponse`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `following` | Boolean | 恒为 false |
| `friend` | Boolean | 恒为 false（取消关注后不再互关） |
| `followerCount` | Integer | 目标用户最新粉丝数 |

错误：本人 → `code=400`，`message="不能关注自己"`；用户不存在 → `code=404`，`message="用户不存在"`。

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": { "following": false, "friend": false, "followerCount": 12 }
}
```

---

## 4. 粉丝列表

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/users/{userId}/followers` |
| 鉴权 | 需要 |
| 描述 | 分页查询关注了目标用户的用户列表 |

**请求参数**

路径参数：`userId`（Long，必填，目标用户 ID）。
查询参数：`pageNum`（Integer，默认 1）、`pageSize`（Integer，默认 20，最大 50）。

**响应数据**

`data` 为 `PageResult<UserSummaryResponse>`，`records` 元素字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Long | 用户 ID |
| `nickname` | String | 昵称 |
| `avatar` | String | 头像 URL，可为 null |
| `following` | Boolean | 当前用户是否已关注该用户 |
| `friend` | Boolean | 当前用户与该用户是否好友 |

错误：目标用户不存在 → `code=404`，`message="用户不存在"`。

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "total": 1,
    "records": [
      { "id": 9, "nickname": "阿木", "avatar": null, "following": true, "friend": false }
    ]
  }
}
```

---

## 5. 关注列表

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/users/{userId}/following` |
| 鉴权 | 需要 |
| 描述 | 分页查询目标用户关注的用户列表 |

**请求参数**

路径参数：`userId`（Long，必填，目标用户 ID）。
查询参数：`pageNum`（默认 1）、`pageSize`（默认 20，最大 50）。

**响应数据**

同接口 4 的 `PageResult<UserSummaryResponse>`。

错误：目标用户不存在 → `code=404`，`message="用户不存在"`。

---

## 6. 用户公开帖子列表

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/users/{userId}/posts` |
| 鉴权 | 需要 |
| 描述 | 分页查询指定用户发布的帖子，按发布时间倒序 |

**请求参数**

路径参数：`userId`（Long，必填）。
查询参数：`pageNum`（默认 1）、`pageSize`（默认 20，最大 50）。

**响应数据**

`data` 为 `PageResult<PostResponse>`，`PostResponse` 字段与既有社区接口一致：
`id`、`userId`、`authorName`、`authorAvatar`、`content`、`images`、`likeCount`、`commentCount`、`likedByMe`、`createdAt`、`comments`（空数组）。

错误：用户不存在 → `code=404`，`message="用户不存在"`。

---

## 7. 我的好友列表

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/users/me/friends` |
| 鉴权 | 需要 |
| 描述 | 分页查询当前用户的全部好友（双向关注），附带私信未读与最后消息摘要 |

**请求参数**

查询参数：`pageNum`（默认 1）、`pageSize`（默认 20，最大 50）。

**响应数据**

`data` 为 `PageResult<FriendResponse>`，`records` 元素字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Long | 好友用户 ID |
| `nickname` | String | 好友昵称 |
| `avatar` | String | 好友头像 URL，可为 null |
| `unreadCount` | Integer | 当前用户与该好友会话的未读消息数；无会话为 0 |
| `lastMessagePreview` | String | 最后一条消息摘要；无会话为 null |
| `lastMessageAt` | LocalDateTime | 最后一条消息时间；无会话为 null |

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "total": 1,
    "records": [
      {
        "id": 9,
        "nickname": "阿木",
        "avatar": null,
        "unreadCount": 2,
        "lastMessagePreview": "周末一起去看材料吗",
        "lastMessageAt": "2026-12-17T10:30:00"
      }
    ]
  }
}
```

---

## 8. 关注信息流

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/posts/following` |
| 鉴权 | 需要 |
| 描述 | 分页查询当前用户关注的用户发布的帖子，按发布时间倒序；请求开始时记录关注流已读时间（小圈红点清零） |

**请求参数**

查询参数：`pageNum`（默认 1）、`pageSize`（默认 20，最大 50）。

**响应数据**

`data` 为 `PageResult<PostResponse>`，字段同社区帖子列表。

说明：
- 关注列表为空时返回 `total=0, records=[]`。
- 服务端在查询前 upsert `t_follow_feed_read.last_read_at = 当前时间`，因此本次返回之后新发布的帖子会再次触发红点。

---

## 9. 会话列表

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/conversations` |
| 鉴权 | 需要 |
| 描述 | 分页查询当前用户的私信会话列表，按最后消息时间倒序 |

**请求参数**

查询参数：`pageNum`（默认 1）、`pageSize`（默认 20，最大 50）。

**响应数据**

`data` 为 `PageResult<ConversationResponse>`，`records` 元素字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `conversationId` | Long | 会话 ID |
| `peerId` | Long | 对方用户 ID |
| `peerNickname` | String | 对方昵称 |
| `peerAvatar` | String | 对方头像 URL，可为 null |
| `lastMessagePreview` | String | 最后一条消息摘要 |
| `lastMessageAt` | LocalDateTime | 最后一条消息时间 |
| `unreadCount` | Integer | 当前用户在该会话的未读消息数 |
| `canSend` | Boolean | 双方当前是否仍为好友（可继续发送） |

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "total": 1,
    "records": [
      {
        "conversationId": 3,
        "peerId": 9,
        "peerNickname": "阿木",
        "peerAvatar": null,
        "lastMessagePreview": "周末一起去看材料吗",
        "lastMessageAt": "2026-12-17T10:30:00",
        "unreadCount": 2,
        "canSend": true
      }
    ]
  }
}
```

---

## 10. 会话详情（与指定用户）

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/conversations/{peerId}` |
| 鉴权 | 需要 |
| 描述 | 打开与指定用户的会话：返回对方信息、好友状态与最新一页消息（按时间正序）；同时将当前用户在该会话的未读数清零 |

**请求参数**

路径参数：`peerId`（Long，必填，对方用户 ID）。
查询参数：`pageNum`（默认 1，1=最新一页，2=更早一页）、`pageSize`（默认 30，最大 50）。

**响应数据**

`data` 结构（`ConversationDetailResponse`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `peerId` | Long | 对方用户 ID |
| `peerNickname` | String | 对方昵称 |
| `peerAvatar` | String | 对方头像 URL，可为 null |
| `friend` | Boolean | 双方当前是否好友（决定能否发送） |
| `conversationId` | Long | 会话 ID；尚无消息时为 null |
| `total` | Long | 消息总数；无会话为 0 |
| `messages` | List\<PrivateMessageResponse\> | 消息列表，按发送时间正序（页内升序） |

`PrivateMessageResponse` 字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Long | 消息 ID |
| `conversationId` | Long | 所属会话 ID |
| `senderId` | Long | 发送者 ID |
| `receiverId` | Long | 接收者 ID |
| `content` | String | 消息内容（纯文本） |
| `createdAt` | LocalDateTime | 发送时间 |

错误：对方用户不存在 → `code=404`，`message="用户不存在"`；`peerId` 为本人 → `code=400`，`message="不能和自己私信"`。

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "peerId": 9,
    "peerNickname": "阿木",
    "peerAvatar": null,
    "friend": true,
    "conversationId": 3,
    "total": 2,
    "messages": [
      { "id": 11, "conversationId": 3, "senderId": 8, "receiverId": 9, "content": "在吗", "createdAt": "2026-12-17T10:28:00" },
      { "id": 12, "conversationId": 3, "senderId": 9, "receiverId": 8, "content": "周末一起去看材料吗", "createdAt": "2026-12-17T10:30:00" }
    ]
  }
}
```

---

## 11. 发送私信

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `POST /api/conversations/{peerId}/messages` |
| 鉴权 | 需要 |
| 描述 | 向好友发送一条纯文本私信；首次发送时自动创建会话；仅好友可发送 |

**请求参数**

路径参数：`peerId`（Long，必填，接收者用户 ID）。

请求体（`SendMessageRequest`）：

| 字段 | 类型 | 必填 | 校验 | 说明 |
| --- | --- | --- | --- | --- |
| `content` | String | 是 | `@NotBlank`、`@Size(max=500)` | 消息内容，纯文本，去除首尾空白后 1–500 字 |

请求样例：

```json
{ "content": "周末一起去看材料吗" }
```

**响应数据**

`data` 为 `PrivateMessageResponse`（字段见接口 10）。

错误：
- 内容为空/超长 → `code=400`，`message` 为校验提示
- 非好友 → `code=400`，`message="仅好友之间可以私信"`
- `peerId` 为本人 → `code=400`，`message="不能和自己私信"`
- 用户不存在 → `code=404`，`message="用户不存在"`

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 12,
    "conversationId": 3,
    "senderId": 8,
    "receiverId": 9,
    "content": "周末一起去看材料吗",
    "createdAt": "2026-12-17T10:30:00"
  }
}
```

---

## 12. 未读汇总（导航红点）

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/notifications/summary` |
| 鉴权 | 需要 |
| 描述 | 返回当前用户的关注通知未读数、关注动态未读新帖数与私信未读总数，供导航红点/角标轮询 |

**请求参数**

无。

**响应数据**

`data` 结构（`NotificationSummaryResponse`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `followUnread` | Integer | 当前用户尚未查看的关注通知数（关注了当前用户且 `t_follow.is_read=0` 的记录数）；>0 时消息入口显示未读角标 |
| `feedUnread` | Integer | 关注对象在关注之后发布且晚于已读时间、当前仍存在的帖子数；>0 时小圈导航显示红点 |
| `messageUnread` | Integer | 所有会话中当前用户的未读私信总数；>0 时消息入口显示未读角标 |

> 消息入口未读角标总数 = `messageUnread + followUnread`。

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": { "followUnread": 1, "feedUnread": 2, "messageUnread": 1 }
}
```

---

## 13. 关注通知列表

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/notifications/follows` |
| 鉴权 | 需要 |
| 描述 | 分页查询关注了当前用户的用户列表（按关注时间倒序），用于消息中心「关注」通知列表；请求开始时将当前用户的关注通知批量标记为已读（`followUnread` 清零） |

**请求参数**

查询参数：`pageNum`（默认 1）、`pageSize`（默认 20，最大 50）。

**响应数据**

`data` 为 `PageResult<FollowNotificationResponse>`，`records` 元素字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `userId` | Long | 关注者用户 ID |
| `nickname` | String | 关注者昵称 |
| `avatar` | String | 关注者头像 URL，可为 null |
| `followedAt` | LocalDateTime | 关注时间 |
| `following` | Boolean | 当前用户是否已回关该用户 |
| `friend` | Boolean | 当前用户与该用户是否好友（互关） |

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "total": 1,
    "records": [
      {
        "userId": 9,
        "nickname": "阿木",
        "avatar": null,
        "followedAt": "2026-12-17T10:30:00",
        "following": false,
        "friend": false
      }
    ]
  }
}
```

说明：
- 重复关注幂等，不新增记录也不重复通知；取消关注删除 `t_follow` 记录，对应通知不再展示；重新关注会重新生成一条未读通知。
- 请求本接口时服务端先将当前用户（`followee_id = 当前用户`）的 `t_follow.is_read` 批量置 1，因此返回后 `followUnread` 为 0。
