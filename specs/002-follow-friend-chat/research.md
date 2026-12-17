# Research: 关注、好友与好友私信

**Date**: 2026-12-17 | **Spec**: [spec.md](./spec.md)

## 决策记录

### 1. 好友关系建模

- **Decision**: 不建好友表，好友 = 双向关注（`t_follow` 同时存在 A→B 与 B→A）。取消关注即自动解除好友。
- **Rationale**: 用户澄清采用「互关即自动成为好友」，派生模型与业务规则同构，不存在双写不一致；查询好友只需两向匹配。
- **Alternatives considered**:
  - 独立 `t_friend` 表 + 状态机：需要关注/取关时同步维护，存在事务与补偿成本，且与自动规则重复。
  - 好友申请/审批表：与已确认规则冲突，超出本期范围。

### 2. 关注动态红点（未读新帖）

- **Decision**: 读时计算。`t_follow_feed_read(user_id, last_read_at)` 记录上次进入关注流时间；未读数 = 关注用户中 `p.created_at > f.created_at`（关注之后发布）且 `(last_read_at IS NULL OR p.created_at > last_read_at)` 的现存帖子数。进入关注流（`GET /api/posts/following`）时先写入 `last_read_at = NOW()`。
- **Rationale**: 发帖零额外写入；取关、删帖、重新关注（新 `f.created_at`）天然正确，无需清理未读记录；与单机 MySQL 规模匹配。
- **Alternatives considered**:
  - 发帖扇出 `t_notification`：写放大、取关/删帖补偿复杂。
  - Redis 计数：持久化与过滤关注前旧帖仍需 DB 信息，收益有限。

### 3. 私信未读与已读

- **Decision**: `t_conversation` 冗余 `low_unread`/`high_unread` 计数。发送消息时同事务内原子 `+1` 接收方计数并更新 `last_message_*`；`GET /api/conversations/{peerId}` 打开会话时将本人计数清零。
- **Rationale**: 复用项目既有冗余计数（`like_count`）模式；会话列表与角标汇总直接读计数，避免消息表聚合。
- **Alternatives considered**:
  - 消息表 `is_read` 逐条标记：批量更新与统计成本高。
  - 单独 `POST /read` 接口：多一次往返且易漏调。

### 4. 会话唯一性与入口

- **Decision**: `t_conversation` 以有序用户对 `(low_user_id, high_user_id)` 唯一（`low=min(a,b)`、`high=max(a,b)`）；聊天页路由 `/messages/:peerId`，首次发送时才创建会话；并发创建捕获 `DuplicateKeyException` 后重查。
- **Rationale**: 避免打开聊天页产生空会话；URL 语义直观；与项目点赞并发幂等处理一致。
- **Alternatives considered**:
  - 以 `conversationId` 为入口：需预创建或额外查询。
  - 每条消息携带双方 ID 不建会话表：列表/未读/最后消息聚合复杂。

### 5. 私信实时性

- **Decision**: 前端进入聊天页加载历史，发送后即时回显；每 5 秒轮询最新一页合并；通知角标每 10–15 秒及路由切换时刷新。
- **Rationale**: 不引入 WebSocket 依赖与连接鉴权；满足 SC-003「5 秒内可见」。
- **Alternatives considered**: WebSocket/SSE：新增依赖与运维复杂度，本期不需要。

### 6. 内容校验与渲染

- **Decision**: 私信仅纯文本，`SendMessageRequest.content` 使用 `@NotBlank` + `@Size(max=500)`；数据库 `VARCHAR(500)`；前端使用 `{{ }}` 插值渲染，不解析 HTML。
- **Rationale**: 防止空白/超长消息与 XSS，符合宪法原则 III。
- **Alternatives considered**: 支持图片/富文本：需上传、内容安全与渲染沙箱，超出本期。

### 7. 分页与参数夹紧

- **Decision**: 沿用既有约定：Controller 层 `pageNum < 1 → 1`、`pageSize < 1 → 20`、`pageSize > 50 → 50`；返回 `PageResult<T>`（`total` + `records`）。
- **Rationale**: 与 `PostController.postList` 一致，MyBatis-Plus 全局 `maxLimit=50` 双保险。
- **Alternatives considered**: 游标分页：当前数据规模无需引入。

### 8. 关注/粉丝/好友列表查询

- **Decision**: 先分页查关系行，再 `selectBatchIds` 批量补用户信息，并批量查询当前用户与列表用户的关注关系以计算 `following/friend`，避免 N+1。
- **Rationale**: 与帖子列表批量查点赞态同一模式。
- **Alternatives considered**: 逐条查询用户：N+1 明显。

### 9. 关注流与用户帖子

- **Decision**: `GET /api/posts/following` 先查我关注的 `followee_id` 集合，再 `in` 查询帖子分页（空集合直接返回空页）；`GET /api/users/{userId}/posts` 按 `user_id` 分页；均复用 `PostServiceImpl.toResponse` 装配与批量点赞态查询。
- **Rationale**: 无需自定义分页 SQL；复用既有装配逻辑，字段与社区列表一致。
- **Alternatives considered**: JOIN 自定义分页 SQL：可行但增加 Mapper 复杂度，当前规模收益有限。

### 10. 关注通知（被关注者消息提示）

- **Decision**: 复用 `t_follow`，新增 `is_read TINYINT NOT NULL DEFAULT 0` 表示被关注者是否已读该关注通知；不新建通知表。关注成功（新插入）即生成未读通知；被关注者打开消息中心「关注」列表（`GET /api/notifications/follows`）时批量置已读；`GET /api/notifications/summary` 返回 `followUnread`；消息入口角标 = `messageUnread + followUnread`。
- **Rationale**: 通知与关注关系同生命周期（取关即移除通知，重新关注重新触发未读），用一张关系表即可同时表达关注、好友派生与通知已读，无需额外表与写放大；与「读时计算红点」的克制思路一致。
- **Alternatives considered**:
  - 独立 `t_follow_notification` 表：多一次写入与清理逻辑，当前只需「谁关注了我 + 是否已读」两个语义，冗余。
  - 复用 `t_follow_feed_read` 加时间列：语义混杂且无法表达单条关注是否已读、重复关注重置。
  - 不删关注通知（取消关注后仍保留历史）：与「关注关系存在才有通知」不一致，且需额外状态字段，本期不做。

### 11. 文档与迁移

- **Decision**: `house_design.sql` 追加 4 张新表；`docs/数据库设计.md` 表总览/ER/说明同步；存量库（本地/部署）按 `CREATE TABLE IF NOT EXISTS` 执行增量 DDL；`docs/部署文档.md` 变更记录补一行。
- **Rationale**: 遵循宪法原则 I 与项目 `docs/` 契约事实源约定。
- **Alternatives considered**: 仅改代码不改文档：违反宪法，禁止。
