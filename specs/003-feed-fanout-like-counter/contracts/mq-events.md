# MQ Contracts: 高并发关注动态流与点赞计数改造

**Feature**: `003-feed-fanout-like-counter` | **Date**: 2026-12-17

> 内部消息契约，供 `FeedOutboxRelay`、`FeedFanoutConsumer`、`LikeCounterServiceImpl`、`LikeRelationConsumer`、`LikeCountFlushConsumer` 对齐字段；所有消息体为 JSON，字段使用 camelCase，与 `dto/message/*` 逐字一致。

## 1. `feed-fanout-topic` — 发帖扇出消息

| 项 | 内容 |
| --- | --- |
| 主题 | `feed-fanout-topic` |
| 消息类型 | 普通消息 |
| 生产者 | `FeedOutboxRelay`（扫描 `t_feed_outbox`） |
| 消费者组 | `feed-fanout-consumer` |
| 消费模式 | 并发消费（`ConsumeMode.CONCURRENTLY`） |
| 幂等键 | `postId`（outbox `uk_post_id` 唯一） |

消息体（`FeedFanoutMessage`）：

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `outboxId` | Long | 是 | `t_feed_outbox.id` |
| `postId` | Long | 是 | 帖子 ID |
| `authorId` | Long | 是 | 作者用户 ID |
| `createdAt` | String | 是 | 帖子发布时间（ISO-8601，用于 ZSet score 计算） |

消费逻辑约定：

1. 校验 `t_post` 存在且 `delivery_mode = 0`；帖子已删除或为 PULL 模式则直接将 outbox 置 `DONE` 并返回。
2. 读取 outbox 当前 `cursor_follower_id`；按 `(followee_id, follower_id)` 索引分页查询 `follower_id > cursor ORDER BY follower_id LIMIT app.feed.fanout-page-size`（默认 500）。
3. 对本批每个粉丝执行 pipeline：`ZADD feed:inbox:{followerId} score postId`、`ZREMRANGEBYRANK feed:inbox:{followerId} 0 -(inboxMaxSize+1)`；每批完成后更新 `cursor_follower_id` 为本批最大 `follower_id`。
4. 无更多粉丝时更新 outbox `status = DONE`、`last_error = NULL`。
5. 任一环节异常向上抛出触发 RocketMQ 重试；重试时从 `cursor_follower_id` 续跑，`ZADD` 幂等不产生重复条目。

---

## 2. `like-relation-topic` — 点赞关系有序消息

| 项 | 内容 |
| --- | --- |
| 主题 | `like-relation-topic` |
| 消息类型 | 顺序消息 |
| 生产者 | `LikeCounterServiceImpl.toggleLike`（`syncSendOrderly`，key = `String.valueOf(userId)`） |
| 消费者组 | `like-relation-consumer` |
| 消费模式 | 顺序消费（`ConsumeMode.ORDERLY`） |
| 幂等语义 | 按 `liked` 执行 `INSERT IGNORE` / `DELETE`，重复消费结果一致 |

消息体（`LikeRelationMessage`）：

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `postId` | Long | 是 | 帖子 ID |
| `userId` | Long | 是 | 点赞用户 ID（同时是顺序消息分区键） |
| `liked` | Boolean | 是 | `true` 点赞 / `false` 取消点赞 |
| `version` | Long | 是 | Redis `like:version:{postId}` 切换后的版本号（排障/追踪用） |
| `occurredAt` | Long | 是 | 操作发生时间毫秒时间戳 |

消费逻辑约定：

- `liked = true`：`INSERT IGNORE INTO t_post_like(post_id, user_id, created_at) VALUES (?, ?, NOW())`。
- `liked = false`：`DELETE FROM t_post_like WHERE post_id = ? AND user_id = ?`。
- 消费异常必须抛出，让顺序消费暂停当前队列并重试，避免后续消息越过失败消息导致状态反转。
- 生产端发送失败：重试 2 次后降级同步执行上述 DB 写入；若同步写入也失败，回滚 Redis 切换并抛 503。

---

## 3. `like-count-flush-topic` — 点赞计数延迟回写消息

| 项 | 内容 |
| --- | --- |
| 主题 | `like-count-flush-topic` |
| 消息类型 | 延迟消息（`delayTimeLevel` 可配置，默认对应 10s；本地测试可调低） |
| 生产者 | `LikeCounterServiceImpl.toggleLike`（防抖标记 `like:flush:scheduled:{postId}` `SET NX` 成功时才发送） |
| 消费者组 | `like-count-flush-consumer` |
| 消费模式 | 并发消费 |
| 幂等语义 | 绝对写回 `t_post.like_count = 最新缓存计数`，重复消费结果一致 |

消息体（`LikeCountFlushMessage`）：

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `postId` | Long | 是 | 帖子 ID |
| `version` | Long | 是 | 调度时的计数版本号（用于版本校验与是否重排判断） |

消费逻辑约定：

1. 读取 `like:version:{postId}`（记作 `latestVersion`）与 `like:count:{postId}`（缺失则回源 `t_post.like_count`）。
2. 执行 `UPDATE t_post SET like_count = ? WHERE id = ?`；若帖子不存在则清理防抖标记并返回。
3. 执行 `like_flush_release.lua`：若当前 `like:version == latestVersion` 则 `DEL like:flush:scheduled:{postId}`；否则保留标记并再发送一条延迟消息，确保回写期间的新变化最终被写回。
4. 消费异常抛出重试；延迟消息本身可能重复投递，绝对写回保证幂等。

---

## 4. 顺序与延迟语义说明

- **顺序消息**：同一 `userId` 的所有点赞/取消点赞进入同一队列，消费端串行处理；失败时顺序消费模式暂停该队列重试，不会出现后一条消息先成功导致的最终状态反转。
- **延迟消息**：只做「计数回写 DB」的合并写，不承担点赞关系落库；延迟窗口内的多次点赞只产生一条回写消息，回写时读取最新计数。
- **故障降级**：RocketMQ 不可用时，`feed-fanout` 由 outbox 中继持续重试；`like-relation` 降级同步写 DB；`like-count-flush` 由定时对账兜底最终一致。
