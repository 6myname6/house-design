# Data Model: 关注、好友与好友私信

**Feature**: `002-follow-friend-chat` | **Date**: 2026-12-17

## 新增表（4 张，MySQL 8 / utf8mb4）

### 1. `t_follow` — 关注关系表

单向关注记录；双向存在即好友。

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `id` | BIGINT | PK, AUTO_INCREMENT | 主键 |
| `follower_id` | BIGINT | NOT NULL | 关注者用户 ID（逻辑外键 → `t_user.id`） |
| `followee_id` | BIGINT | NOT NULL | 被关注者用户 ID（逻辑外键 → `t_user.id`） |
| `is_read` | TINYINT | NOT NULL, DEFAULT 0 | 被关注者是否已读该条关注通知：0 未读 / 1 已读 |
| `created_at` | DATETIME | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 关注时间；用于过滤「关注前旧帖」与关注通知时间 |

索引：
- `UNIQUE KEY uk_follower_followee (follower_id, followee_id)`：同一对用户仅一条，防重复关注
- `KEY idx_followee (followee_id)`：查粉丝列表

业务约束：
- `follower_id != followee_id`（Service 层校验，禁止关注自己）
- 取消关注 = 删除该行；好友关系随双向缺失自动解除，对应关注通知随之移除
- 重新关注生成新行与新 `created_at`，旧帖不补发红点，并重新触发一条未读关注通知
- 关注通知复用本表：新关注插入 `is_read=0`；重复关注幂等不新增行、不重置已读；被关注者查看关注通知列表时将 `followee_id=当前用户` 的行批量置 `is_read=1`；未读数 = `followee_id=当前用户 AND is_read=0` 的行数

### 2. `t_follow_feed_read` — 关注动态已读记录表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `user_id` | BIGINT | PK | 用户 ID（逻辑外键 → `t_user.id`） |
| `last_read_at` | DATETIME | NOT NULL | 上次进入「关注」信息流的时间 |
| `last_read_post_id` | BIGINT | NULL | 上次进入关注流时库中最大帖子 ID（同秒内新帖去重） |

业务约束：
- 无记录视为从未读过（所有「关注之后发布」的帖子均计未读）
- 进入关注流时 upsert 为请求开始时刻，并记录当前最大帖子 ID；未读判定为 `created_at > last_read_at` 或 `created_at = last_read_at AND id > last_read_post_id`（帖子与已读时间均为秒级 DATETIME，避免进入关注流后同秒新帖漏计红点）

### 3. `t_conversation` — 私信会话表

一对好友的对话容器；`low_user_id < high_user_id` 保证同一对用户唯一。

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `id` | BIGINT | PK, AUTO_INCREMENT | 会话 ID |
| `low_user_id` | BIGINT | NOT NULL | 两名参与者中较小的用户 ID |
| `high_user_id` | BIGINT | NOT NULL | 两名参与者中较大的用户 ID |
| `last_message_id` | BIGINT | NULL | 最后一条消息 ID |
| `last_message_preview` | VARCHAR(255) | NULL | 最后一条消息摘要（内容截断至 200 字内） |
| `last_message_at` | DATETIME | NULL | 最后一条消息时间（会话列表排序依据） |
| `low_unread` | INT | NOT NULL, DEFAULT 0 | `low_user_id` 的未读消息数 |
| `high_unread` | INT | NOT NULL, DEFAULT 0 | `high_user_id` 的未读消息数 |
| `created_at` | DATETIME | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 创建时间 |
| `updated_at` | DATETIME | NOT NULL, DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP | 更新时间 |

索引：
- `UNIQUE KEY uk_pair (low_user_id, high_user_id)`：一对用户仅一个会话
- `KEY idx_high_last (high_user_id, last_message_at)`：查询 `high_user_id = me` 的会话并排序

业务约束：
- 首次发送消息时创建；并发创建捕获 `DuplicateKeyException` 后按用户对重查
- 发送消息同事务：插入消息 → 原子更新会话最后消息字段 → 接收方未读 `+1`
- 打开会话（`GET /api/conversations/{peerId}`）：清零当前用户的未读计数
- 好友解除后会话保留，不再允许发送新消息

### 4. `t_private_message` — 私信消息表

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| `id` | BIGINT | PK, AUTO_INCREMENT | 消息 ID |
| `conversation_id` | BIGINT | NOT NULL | 所属会话（逻辑外键 → `t_conversation.id`） |
| `sender_id` | BIGINT | NOT NULL | 发送者用户 ID |
| `receiver_id` | BIGINT | NOT NULL | 接收者用户 ID |
| `content` | VARCHAR(500) | NOT NULL | 纯文本消息内容，1–500 字符（去除首尾空白后非空） |
| `created_at` | DATETIME | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 发送时间 |

索引：
- `KEY idx_conversation_id (conversation_id, id)`：按会话倒序分页读取消息

业务约束：
- 仅好友（双向关注）可发送；非好友/解除好友后发送返回业务错误 400「仅好友之间可以私信」
- 不能给自己发消息（400）
- 消息不可编辑/撤回/删除（本期不做）

## 关系说明

```text
t_user 1 ──< N t_follow (follower_id)   关注者维度
t_user 1 ──< N t_follow (followee_id)   被关注者维度（同时承载被关注者的关注通知未读标记 is_read）
好友(A,B) ⇔ ∃ t_follow(A→B) ∧ ∃ t_follow(B→A)

t_user 1 ── 1 t_follow_feed_read
t_user N ──< N t_conversation (low_user_id / high_user_id，有序用户对唯一)
t_conversation 1 ──< N t_private_message
```

## 既有表变更

- **无**：`t_user`、`t_post`、`t_post_comment`、`t_post_like`、`t_comment_like` 等存量表结构不变。
- 关注流/红点只读 `t_post.created_at` 与 `t_follow.created_at`，不需要在 `t_post` 上新增列。

## 建表脚本落位

- 追加到 `backend/src/main/resources/db/house_design.sql`（新建环境首启自动执行）
- 存量库（本地/部署）手动执行同段 `CREATE TABLE IF NOT EXISTS` 增量 DDL
