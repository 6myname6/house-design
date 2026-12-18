# Data Model: 高并发关注动态流与点赞计数改造

**Feature**: `003-feed-fanout-like-counter` | **Date**: 2026-12-17

## 一、MySQL 变更（MySQL 8 / utf8mb4）

### 1. `t_post` — 帖子表（新增列与索引）

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `delivery_mode` | TINYINT | NOT NULL, DEFAULT 0 | 分发模式：`0`=PUSH 写扩散（普通作者）/ `1`=PULL 读扩散（超大 V）；发帖时按粉丝量与阈值判定并固化，不回溯 |

索引变更：

- 新增 `KEY idx_user_mode_created (user_id, delivery_mode, created_at, id)`：支撑拉模式按作者集合 + `delivery_mode=1` + `(created_at, id)` 游标查询；也可服务用户主页帖子倒序查询。
- 保留既有 `PRIMARY KEY (id)`、`KEY idx_user_id (user_id)`。

业务约束：

- 存量帖子迁移时统一回填 `delivery_mode = 0`（历史帖子按推模式处理，读链路可正常回源）。
- 帖子删除沿用物理删除；读链路批量回表过滤已删帖子，不在删帖时广播清理收件箱。

### 2. `t_follow` — 关注关系表（新增索引）

- 新增 `KEY idx_followee_follower (followee_id, follower_id)`：扇出消费端按 `followee_id = 作者 AND follower_id > 游标 ORDER BY follower_id LIMIT N` 分页拉粉丝，避免全表扫描/临时排序。
- 保留既有 `UNIQUE KEY uk_follower_followee (follower_id, followee_id)` 与 `KEY idx_followee (followee_id)`。

### 3. `t_post_like` — 帖子点赞表（新增索引，作为最终事实表）

- 新增 `KEY idx_user_id (user_id)`：用户点赞集合缓存缺失时按 `user_id` 批量回填 `like:user:{userId}`。
- 保留既有 `UNIQUE KEY uk_post_user (post_id, user_id)`（幂等落库 `INSERT IGNORE` 依赖）。
- 该表是点赞关系的最终事实来源；`t_post.like_count` 与 Redis 计数均为派生数据。

### 4. `t_feed_outbox` — 发帖扇出任务表（新增）

与帖子写入同事务登记，保证发帖扇出任务不丢、消费可断点续跑。

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `id` | BIGINT | PK, AUTO_INCREMENT | 主键 |
| `post_id` | BIGINT | NOT NULL | 帖子 ID（逻辑外键 → `t_post.id`） |
| `author_id` | BIGINT | NOT NULL | 作者用户 ID（逻辑外键 → `t_user.id`） |
| `delivery_mode` | TINYINT | NOT NULL, DEFAULT 0 | 分发模式快照：`0`=PUSH / `1`=PULL（仅 PUSH 需要扇出；PULL 可不入表或直接标记 DONE，建议仅 PUSH 插入） |
| `status` | TINYINT | NOT NULL, DEFAULT 0 | 任务状态：`0`=PENDING 待投递 / `1`=SENT 已投递消费中 / `2`=DONE 完成 / `3`=FAILED 超过重试上限待人工/补偿 |
| `cursor_follower_id` | BIGINT | NOT NULL, DEFAULT 0 | 已处理到的粉丝分页游标（本批最大 `follower_id`），重试从该值之后继续 |
| `retry_count` | INT | NOT NULL, DEFAULT 0 | 已重试次数 |
| `next_retry_at` | DATETIME | NULL | 下次允许重试时间（退避） |
| `last_error` | VARCHAR(512) | NULL | 最近一次失败原因（截断，不含敏感信息） |
| `created_at` | DATETIME | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 创建时间 |
| `updated_at` | DATETIME | NOT NULL, DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP | 更新时间（SENT 超时重发依据） |

索引：

- `UNIQUE KEY uk_post_id (post_id)`：同一帖子仅一条扇出任务
- `KEY idx_status_next_retry (status, next_retry_at)`：中继扫描待投递/待重试任务

业务约束：

- 仅 `delivery_mode = 0`（PUSH）的帖子在发帖事务内插入 outbox 行；`delivery_mode = 1`（PULL）不写 outbox、不发扇出消息。
- 中继投递成功置 `SENT`；消费端每处理一批粉丝更新 `cursor_follower_id`，全部拉完置 `DONE`。
- `SENT` 超过 `app.feed.outbox-sent-timeout-seconds`（默认 60s）仍未 `DONE` 视为可能丢消息，由中继重发（消费端幂等）。
- 消费/投递失败按退避更新 `retry_count`/`next_retry_at`，超过 `app.feed.outbox-max-retry`（默认 10）置 `FAILED` 并告警日志。

### 5. `t_follow_feed_read` — 关注动态已读记录表（结构不变）

沿用既有 `user_id(PK)`、`last_read_at`、`last_read_post_id`：

- `last_read_at` 为秒级 DATETIME，作为收件箱 ZSet 已读水位（换算为毫秒 score）；`last_read_post_id` 作为同秒/同分帖子的次级水位。
- 仅 `GET /api/posts/following` 不带游标（首次加载）时 upsert 推进水位；带游标翻页不修改。
- 未读判定：推模式 `score > lastReadScore` 或 `score == lastReadScore AND postId > last_read_post_id`；拉模式 `created_at`/`id` 晚于水位且现存。

## 二、Redis 键设计（Redis 7）

| 键 | 类型 | 字段/成员 | TTL | 用途 |
| --- | --- | --- | --- | --- |
| `feed:inbox:{userId}` | ZSet | member=`postId`，score=发布时间毫秒 | 无（按容量裁剪） | 用户推模式收件箱；`ZADD` 去重，`ZREMRANGEBYRANK` 保留最新 `inbox-max-size`（默认 1000）条 |
| `feed:pull_authors:{userId}` | Set | member=采用读扩散的关注作者 ID（空集合写入哨兵 `"0"` 表示已加载为空） | 无（可重建） | 读链路拉取作者集合；关注/取关维护，缓存缺失从 DB 重建，阈值跨越由 `FeedTierSyncJob` 同步 |
| `feed:tier:synced` | Set | member=已同步为读扩散的大 V 作者 ID | 无 | `FeedTierSyncJob` 防重复全量同步标记 |
| `like:count:{postId}` | String | 整数 | 无 | 帖子实时点赞计数；`INCR/DECR` 在 Lua 中原子执行；缺失时由 `t_post.like_count` 回填 |
| `like:user:{userId}` | Set | member=`postId` | 无（可重建） | 用户已点赞帖子集合；切换在 Lua 中原子 `SISMEMBER/SADD/SREM`；缺失时由 `t_post_like` 回填 |
| `like:version:{postId}` | String | 整数 | 无 | 每次点赞切换递增；延迟回写与对账用于版本保护 |
| `like:flush:scheduled:{postId}` | String | `1` | `delay+5s` | 延迟回写防抖标记，`SET NX` 保证同一窗口只发一条延迟消息 |
| `like:hot` | ZSet | member=`postId`，score=最近操作时间毫秒 | 无（按窗口清理） | 对账候选热帖集合；对账任务扫描最近 N 小时被操作过的帖子 |
| `like:reconcile:lock` | String | 实例标识 | 对账周期级短 TTL | 对账任务分布式锁，防多实例重复执行 |

> 新增 Redis 键必须同步写入 `docs/数据库设计.md`「Redis 键设计」与 `docs/部署文档.md`。

## 三、RocketMQ 主题与消息（内部契约，详见 `contracts/mq-events.md`）

| 主题 | 类型 | 生产者 | 消费者组 | 说明 |
| --- | --- | --- | --- | --- |
| `feed-fanout-topic` | 普通消息 | `FeedOutboxRelay` | `feed-fanout-consumer` | 触发帖子扇出；消费端分页拉粉丝批量写收件箱并更新 outbox 进度 |
| `like-relation-topic` | 顺序消息（key=`userId`） | `LikeCounterServiceImpl` | `like-relation-consumer`（ORDERLY） | 将点赞/取消点赞关系按用户顺序幂等落库 `t_post_like` |
| `like-count-flush-topic` | 延迟消息 | `LikeCounterServiceImpl` | `like-count-flush-consumer` | 将 Redis 最新计数绝对回写 `t_post.like_count` |

## 四、存量库增量 DDL（手动执行一次）

> 新建环境由 `house_design.sql` 建表定义直接生效；存量库（本地/部署）需先执行以下增量 DDL 再发布代码。

```sql
-- 1. t_post 增加分发模式与组合索引
ALTER TABLE `t_post`
    ADD COLUMN `delivery_mode` TINYINT NOT NULL DEFAULT 0 COMMENT '分发模式：0=PUSH写扩散 1=PULL读扩散' AFTER `comment_count`,
    ADD KEY `idx_user_mode_created` (`user_id`, `delivery_mode`, `created_at`, `id`);

-- 2. t_follow 增加扇出分页索引
ALTER TABLE `t_follow`
    ADD KEY `idx_followee_follower` (`followee_id`, `follower_id`);

-- 3. t_post_like 增加用户维度索引
ALTER TABLE `t_post_like`
    ADD KEY `idx_user_id` (`user_id`);

-- 4. 新建发帖扇出任务表
CREATE TABLE IF NOT EXISTS `t_feed_outbox` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `post_id` BIGINT NOT NULL COMMENT '帖子 ID（逻辑外键 → t_post.id）',
    `author_id` BIGINT NOT NULL COMMENT '作者用户 ID（逻辑外键 → t_user.id）',
    `delivery_mode` TINYINT NOT NULL DEFAULT 0 COMMENT '分发模式快照：0=PUSH 1=PULL',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0=PENDING 1=SENT 2=DONE 3=FAILED',
    `cursor_follower_id` BIGINT NOT NULL DEFAULT 0 COMMENT '已处理到的粉丝分页游标',
    `retry_count` INT NOT NULL DEFAULT 0 COMMENT '重试次数',
    `next_retry_at` DATETIME DEFAULT NULL COMMENT '下次重试时间',
    `last_error` VARCHAR(512) DEFAULT NULL COMMENT '最近失败原因',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_post_id` (`post_id`),
    KEY `idx_status_next_retry` (`status`, `next_retry_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '发帖扇出任务表';
```

## 五、关系与流程说明

```text
t_user 1 ──< N t_post (delivery_mode: 0 推 / 1 拉)
t_user 1 ──< N t_follow (followee_id)  ── 扇出消费端分页拉粉丝（idx_followee_follower）
t_post 1 ── 1 t_feed_outbox（仅 PUSH 帖子）── 中继投递 feed-fanout-topic ── 消费写 feed:inbox:{followerId}
t_user 1 ── 1 feed:inbox:{userId}（ZSet，容量上限）
t_user 1 ── 1 feed:pull_authors:{userId}（Set，拉模式作者）
t_user 1 ── 1 t_follow_feed_read（已读水位：last_read_at + last_read_post_id）
t_post 1 ──< N t_post_like（最终事实）── 对账修正 t_post.like_count 与 like:count:{postId}
t_user 1 ── 1 like:user:{userId}（Set，已赞帖子）
```

## 六、建表脚本落位

- 更新 `backend/src/main/resources/db/house_design.sql` 中 `t_post`、`t_follow`、`t_post_like` 建表定义，并在末尾追加 `t_feed_outbox` 的 `CREATE TABLE IF NOT EXISTS`。
- `docs/数据库设计.md` 同步：表结构总览、`t_post`/`t_follow`/`t_post_like` 字段与索引说明、新增 §19 `t_feed_outbox`、ER 图与「Redis 键设计」。
- `docs/部署文档.md` 同步：RocketMQ 服务、环境变量、存量库增量 DDL 与变更记录。
