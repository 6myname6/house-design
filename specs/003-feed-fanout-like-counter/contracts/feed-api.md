# API Contracts: 高并发关注动态流与点赞计数改造

**Feature**: `003-feed-fanout-like-counter` | **Date**: 2026-12-17

通用约定（沿用项目既有规范）：

- 除登录/注册外全部接口需 `Authorization: Bearer <token>`，未登录返回 HTTP 401。
- 业务成功：HTTP 200，`{ "code": 200, "message": "success", "data": ... }`。
- 业务失败：HTTP 200，`body.code` 非 200（400/404/503 等），`message` 为提示文案；不存在与越权统一 404。
- 时间字段为 `LocalDateTime`，JSON 形如 `"2026-12-17T10:30:00"`。

---

## 1. 关注信息流（游标分页，契约升级）

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/posts/following` |
| 鉴权 | 需要 |
| 描述 | 查询当前用户关注对象的帖子信息流，合并推模式收件箱与超大 V 读扩散帖子，按发布时间与帖子 ID 倒序；首次加载（不带 `cursor`）推进已读水位并清零红点，带游标翻页不修改水位 |

**请求参数**

Query 参数：

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `cursor` | String | 否 | 游标，格式 `"<score>:<postId>"`；不传表示首次加载（推进已读水位），传入表示加载该游标之后的数据 |
| `pageSize` | Integer | 否 | 每页条数，默认 20，`<1` 修正为 20，`>50` 修正为 50 |

错误：

- `cursor` 格式非法（非 `数字:数字`、score 为负、postId 非正）→ `code=400`，`message="游标格式错误"`。
- Redis 不可用时服务端自动回退数据库查询，接口契约不变。

**响应数据**

`data` 结构（`FeedPageResult<PostResponse>`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `records` | PostResponse[] | 当前页帖子列表，按 `createdAt` 倒序、同时间按 `id` 倒序；已删除帖子不返回；最多 50 条 |
| `nextCursor` | String | 下一页游标 `"<score>:<postId>"`；`hasMore=false` 时为 `null` |
| `hasMore` | Boolean | 是否还有更多数据 |

`PostResponse` 字段沿用既有契约（`id`、`userId`、`authorName`、`authorAvatar`、`content`、`images`、`likeCount`、`likedByMe`、`commentCount`、`createdAt`），其中 `likeCount` 优先取实时计数缓存、缺失回源数据库；`likedByMe` 优先取用户点赞集合缓存、缺失回源数据库。

响应样例（首次加载）：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "records": [
      {
        "id": 102,
        "userId": 7,
        "authorName": "小满",
        "authorAvatar": "https://example.cos.ap-guangzhou.myqcloud.com/avatars/a.png",
        "content": "客厅用了奶油风，采光一下子通透了",
        "images": ["https://example.cos.ap-guangzhou.myqcloud.com/posts/1.png"],
        "likeCount": 128,
        "likedByMe": true,
        "commentCount": 6,
        "createdAt": "2026-12-17T10:30:00"
      }
    ],
    "nextCursor": "1794882600000:102",
    "hasMore": true
  }
}
```

翻页请求示例：`GET /api/posts/following?cursor=1794882600000:102&pageSize=20`。

---

## 2. 帖子点赞 / 取消点赞（结构不变，语义升级）

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `POST /api/posts/{postId}/like` |
| 鉴权 | 需要 |
| 描述 | 切换当前用户对指定帖子的点赞状态；实时点赞数由缓存原子增减并立即返回，点赞关系按用户顺序异步落库，计数经延迟消息回写数据库冗余字段；同一用户重复/并发点击幂等且最终状态与最后一次操作一致 |

**请求参数**

路径参数：

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `postId` | Long | 是 | 帖子 ID |

无请求体。

**响应数据**

`data` 结构（`LikeResult`，字段不变）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `likeCount` | Integer | 操作后的实时点赞总数 |
| `liked` | Boolean | 操作后的当前用户点赞状态：`true` 已赞 / `false` 未赞 |

错误：

- 帖子不存在或已删除 → `code=404`，`message="点赞帖子不存在或已被删除"`。
- 缓存、消息重试与数据库降级全部失败 → `code=503`，`message="服务繁忙，请稍后重试"`（不静默成功）。

响应样例（点赞）：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "likeCount": 129,
    "liked": true
  }
}
```

---

## 3. 帖子列表 / 帖子详情（契约不变，点赞来源升级）

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/posts`、`GET /api/posts/{id}` |
| 鉴权 | 需要 |
| 描述 | 返回字段与分页方式不变；`likeCount` 优先读取 Redis 实时计数，缺失时回源 `t_post.like_count`；`likedByMe` 优先读取用户点赞集合缓存，缺失时批量回源 `t_post_like` 并回填缓存 |

**请求参数**

沿用既有契约（`GET /api/posts?mine=&pageNum=&pageSize=`、`GET /api/posts/{id}`），无变更。

**响应数据**

沿用既有 `PageResult<PostResponse>` / `PostResponse` 结构，无新增/删除字段；`likeCount`、`likedByMe` 语义为实时值（最终以数据库点赞关系表对账修正）。

---

## 4. 未读汇总（契约不变，`feedUnread` 口径升级）

**基本信息**

| 项 | 内容 |
| --- | --- |
| 路径 | `GET /api/notifications/summary` |
| 鉴权 | 需要 |
| 描述 | 返回关注通知未读、关注动态未读新帖数与私信未读总数；`feedUnread` 改为「推模式收件箱水位之后帖子数 + 拉模式作者水位之后现存帖子数」之和 |

**请求参数**

无。

**响应数据**

`data` 结构（`NotificationSummaryResponse`，字段不变）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `followUnread` | Integer | 关注通知未读数（不变） |
| `feedUnread` | Integer | 关注动态未读新帖数（推/拉两路合并口径；只统计水位之后发布且当前存在的帖子） |
| `messageUnread` | Integer | 私信未读总数（不变） |

响应样例：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "followUnread": 0,
    "feedUnread": 3,
    "messageUnread": 1
  }
}
```
