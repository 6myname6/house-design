# Implementation Plan: 关注、好友与好友私信

**Branch**: `002-follow-friend-chat` | **Date**: 2026-12-17 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/002-follow-friend-chat/spec.md`

## Summary

围绕「关注」构建三层能力：①单向关注关系（关注/取消关注、公开主页、关注/粉丝/好友列表、被关注者收到站内关注通知）；②好友关系由双向关注自动派生（互关即好友、取关即解除，不单独建好友表与审批流）；③好友间纯文本私信（会话列表、聊天页、未读计数）与「关注的人发帖」站内红点（小圈导航红点 + 小圈「关注」信息流，服务端记录已读时间点）。

后端新增 4 张表（`t_follow`、`t_follow_feed_read`、`t_conversation`、`t_private_message`，其中 `t_follow.is_read` 承载被关注者的关注通知未读标记）、3 个 Controller（`SocialController`、`MessageController`、`NotificationController`）与 `PostController` 的 1 个查询接口；前端新增用户主页、消息列表（含「关注」通知 Tab）、聊天页 3 个页面与通知角标 store，改造 TabBar（小圈红点 + 消息入口未读角标=私信+关注通知）、Community（「关注」Tab + 作者跳转）、PostDetail（作者跳转）、Profile（社交入口）。私信采用页面刷新 + 轮询，不引入 WebSocket/新依赖。

## Technical Context

**Language/Version**: JDK 17（Spring Boot 3.2.5）+ JavaScript（Vue 3.5 / Vite 5）

**Primary Dependencies**: Spring Web / MyBatis-Plus / Jakarta Validation / Lombok；Vue Router 4 / Pinia / Element Plus / Axios（**不新增依赖**）

**Storage**: MySQL 8 新增 4 张表；Redis 不新增 key；COS 不涉及

**Testing**: 后端 `mvn clean test`；前端 `npm run build`；人工冒烟见 [quickstart.md](./quickstart.md)

**Target Platform**: Web（Chrome/Edge/Safari 近两版本），Docker Compose 单机部署

**Project Type**: Web application（`backend/` + `frontend/` 全栈单体）

**Performance Goals**: 公开主页/关注操作 P95 < 200ms；会话列表与关注信息流首屏 < 1s；通知汇总接口 P95 < 100ms；单次列表查询 SQL ≤ 5 条（无 N+1）

**Constraints**: 不新增第三方依赖；不新增 Redis key；私信首期仅纯文本（≤ 500 字）；不做实时推送（轮询 5–10s）；不改动既有接口契约（仅扩展 PostController）

**Scale/Scope**: 新增 4 表、12 个接口、3 个前端页面、1 个 Pinia store、4 处页面改造；涉及文件约 35 个

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则 | 门禁要求 | 本方案落实 | 结论 |
| --- | --- | --- | --- |
| I. 文档先行，契约单一事实源 | 先改 `docs/` 再写代码，接口三段式与 DTO 逐字一致 | Phase 1 先更新 `docs/需求文档.md`（新增社交模块 R-1~R-4）、`docs/接口文档.md`（§9 社交与私信，三段式 + 样例）、`docs/数据库设计.md`（4 张新表）、`docs/TODO.md`，并同步 `house_design.sql` | PASS |
| II. 分层与职责单一 | Controller 收参/调 Service/包 Result；DTO 不复用实体 | 新增 Controller 只做参数校验/夹紧与委派；业务落 `FollowServiceImpl`/`MessageServiceImpl`/`PostServiceImpl`；请求用 `SendMessageRequest`，响应用独立 Response DTO，不暴露实体 | PASS |
| III. 安全与隐私默认从严 | 归属取 `UserContext`；不存在与越权统一 404；禁止 null 表达失败 | 全部接口走既有 `JwtInterceptor`；会话/消息按参与者校验，非参与者统一 404；公开主页不返回邮箱/密码；私信内容 `@Valid` 非空 + `@Size(max=500)`，前端纯文本渲染；日志只记 `userId/peerId/messageId` | PASS |
| IV. 可验证的交付门禁 | 后端测试 + 前端构建通过 | 末尾任务执行 `mvn clean test`、`npm run build`，并按 quickstart 冒烟；交付说明写明结果 | PASS |
| V. 克制演进 | 最小改动、不加依赖、不无关重构 | 好友由双向关注派生不建表；红点按读时查询不建扇出通知表；私信轮询不引入 WebSocket；复用 `PostResponse`/`PageResult`/`Result`；不改既有接口字段 | PASS |

**Post-Phase-1 复核**：设计未新增依赖/Redis key，未引入越权路径；4 张新表均为最小必要字段。五条原则全部 PASS，无 Complexity Tracking 条目。

## 关键取舍

| 取舍点 | 选择 | 为什么 | 被否方案 |
| --- | --- | --- | --- |
| 好友关系建模 | 不建好友表，由双向关注派生（`t_follow` 存在 A→B 与 B→A 即好友） | 用户已澄清「互关即好友、取关自动解除」，派生模型天然一致，无双写/状态漂移；无需申请/审批流 | ①独立 `t_friend` 表 + 状态机：与「互关即好友」重复，需在关注/取关两处同步维护；②好友申请表：与已定规则冲突，超出本期范围 |
| 关注动态红点实现 | 按读时查询：`t_follow`（关注时间）+ `t_post`（帖子时间）+ `t_follow_feed_read.last_read_at` 计算未读数，进入关注流时更新已读时间 | 无写放大（发帖不写扇出记录），关注/取关/删帖天然生效，无需清理脏未读；与项目单机 MySQL 规模匹配 | ①发帖扇出 `t_notification` 逐关注者写记录：写放大、取关/删帖需补偿；②Redis 计数：需处理持久化与关注前旧帖过滤，复杂度更高 |
| 关注通知建模 | 复用 `t_follow.is_read`：新关注插入未读行，被关注者打开「关注」通知列表批量置已读，取关删行即移除通知 | 通知与关注关系同生命周期；无需新表与额外清理任务；重复关注幂等不重复通知；与好友派生、红点共用同一关系表 | ①独立 `t_follow_notification` 表：多写一次、取关需同步清理；②复用 `t_follow_feed_read` 时间列：无法表达单条已读与重复关注重置 |
| 私信未读计数 | 在 `t_conversation` 存 `low_unread/high_unread` 冗余计数，发送时原子 `+1`，打开会话时清零 | 与项目 `like_count` 冗余计数模式一致；列表/角标一次查询即可汇总，避免 `COUNT` 关联 | 每条消息 `is_read` 标记 + 聚合统计：查询成本高、标记已读需批量 UPDATE |
| 会话标识与接口形态 | 会话按有序用户对 `(low_user_id, high_user_id)` 唯一；前端以 `peerId` 进入聊天页（`/messages/:peerId`），首次发送时才创建会话 | 避免「打开聊天页就产生空会话」；URL 对用户语义直观；一对用户只有一个会话 | 以 `conversationId` 为入口：需要预创建空会话或额外查询会话 ID，多一次请求与空数据 |
| 已读清零时机 | `GET /api/conversations/{peerId}` 与 `GET /api/posts/following` 在服务端顺手记录已读 | 打开即清零，一次请求完成，避免前端漏调导致红点不消；与「进入即已读」需求一致 | 额外 `POST /read` 接口：多一次往返，且存在加载成功但标记失败的中间态 |
| 私信实时性 | 前端进入页面/发送后刷新 + 5–10 秒轮询 | 不引入 WebSocket 依赖与连接管理，满足 SC-003（5 秒级可见） | WebSocket/SSE：新增依赖与鉴权通道，超出本期范围 |
| 私信内容形态 | 仅纯文本，后端 `@Size(max=500)`，前端按纯文本插值渲染 | 满足核心沟通需求，规避图片上传/内容安全/渲染 XSS 面 | 图片/表情/撤回：范围膨胀，留待后续迭代 |

## Project Structure

### Documentation (this feature)

```text
specs/002-follow-friend-chat/
├── spec.md              # 需求规格（已产出）
├── plan.md              # 本文件
├── research.md          # Phase 0 技术决策记录
├── data-model.md        # Phase 1 数据模型（4 张新表 + 约束）
├── contracts/
│   └── social-api.md    # Phase 1 接口契约（12 个接口）
├── quickstart.md        # 端到端验证步骤
├── tasks.md             # 任务拆解（/speckit-tasks 产出）
└── checklists/
    └── requirements.md  # 需求质量清单（已产出）
```

### Source Code (repository root)

```text
backend/src/main/java/com/housedesign/
├── controller/
│   ├── SocialController.java          # 新增 /api/users/**（主页/关注/列表/好友）
│   ├── MessageController.java         # 新增 /api/conversations/**（会话/消息）
│   ├── NotificationController.java    # 新增 /api/notifications/summary
│   └── PostController.java            # 新增 GET /api/posts/following
├── Service/
│   ├── FollowService.java + impl/FollowServiceImpl.java
│   ├── MessageService.java + impl/MessageServiceImpl.java
│   └── PostService.java + impl/PostServiceImpl.java   # 新增关注流与用户帖子查询
├── entity/          Follow.java / FollowFeedRead.java / Conversation.java / PrivateMessage.java
├── mapper/          FollowMapper.java / FollowFeedReadMapper.java / ConversationMapper.java / PrivateMessageMapper.java
└── dto/
    ├── request/SendMessageRequest.java
    └── response/    UserProfileResponse / UserSummaryResponse / FollowStatusResponse / FriendResponse
                     ConversationResponse / ConversationDetailResponse / PrivateMessageResponse / NotificationSummaryResponse

backend/src/main/resources/db/house_design.sql   # 追加 4 张表 DDL

frontend/src/
├── api/social.js / message.js         # 新增接口封装
├── stores/notification.js             # 新增：feedUnread / messageUnread 角标状态
├── router/index.js                    # 新增 /users/:id、/messages、/messages/:peerId
├── layout/TabBar.vue                  # 新增「消息」导航项 + 小圈红点 + 消息未读角标
├── views/UserProfile.vue              # 新增：公开主页（关注/好友/发私信/帖子/关注/粉丝）
├── views/Messages.vue                 # 新增：会话列表 + 好友列表
├── views/Chat.vue                     # 新增：与某好友的聊天页（轮询）
├── views/Community.vue                # 新增「全部/关注」Tab + 作者点击跳主页
├── views/PostDetail.vue               # 作者点击跳主页
└── views/Profile.vue                  # 新增「我的好友/关注/粉丝」入口

docs/
├── 需求文档.md / 接口文档.md / 数据库设计.md / TODO.md / 部署文档.md（变更记录）
```

**Structure Decision**: 沿用既有分层与目录约定。后端按领域拆 `SocialController`（用户关系）、`MessageController`（私信）、`NotificationController`（角标汇总），`PostController` 仅追加关注流查询；前端按 `api → stores → views/components` 落位，新页面沿用既有 `.page` + `.page-header` 骨架与 `--hd-*` 设计令牌，不新建独立视觉体系。

## 接口设计摘要（Phase 1 契约详见 contracts/social-api.md）

| 分组 | 接口 | 说明 |
| --- | --- | --- |
| 用户主页 | `GET /api/users/{userId}` | 公开主页：昵称/头像/帖子数/关注数/粉丝数/是否已关注/是否被关注/是否好友/是否本人 |
| 关注操作 | `POST /api/users/{userId}/follow`、`DELETE /api/users/{userId}/follow` | 关注 / 取消关注，幂等；返回 `{ following, friend, followerCount }` |
| 关系列表 | `GET /api/users/{userId}/followers`、`GET /api/users/{userId}/following` | 粉丝 / 关注列表（分页，含当前用户对每项的关注与好友态） |
| 用户内容 | `GET /api/users/{userId}/posts` | 该用户公开帖子（复用 `PostResponse`） |
| 我的好友 | `GET /api/users/me/friends` | 互关好友列表（含私信未读数与最后消息摘要） |
| 关注流 | `GET /api/posts/following` | 关注对象帖子（复用 `PostResponse`）；请求开始时记录已读时间 |
| 会话 | `GET /api/conversations`、`GET /api/conversations/{peerId}` | 会话列表 / 与某用户的会话详情（最新一页消息，按时间正序；打开即清零本人未读） |
| 发消息 | `POST /api/conversations/{peerId}/messages` | 仅好友可发；首次发送自动创建会话；body `{ content }` |
| 关注通知 | `GET /api/notifications/follows` | 被关注者的关注通知列表（分页，含关注时间与关注/好友态）；请求即批量置已读 |
| 角标汇总 | `GET /api/notifications/summary` | `{ followUnread, feedUnread, messageUnread }`，供导航红点与未读角标轮询；消息入口角标 = `messageUnread + followUnread` |

## 数据模型摘要（详见 data-model.md）

| 表 | 关键字段 | 约束 |
| --- | --- | --- |
| `t_follow` | `follower_id`、`followee_id`、`is_read`、`created_at` | `UNIQUE(follower_id, followee_id)`，索引 `followee_id`；`is_read` 为被关注者关注通知未读标记 |
| `t_follow_feed_read` | `user_id`(PK)、`last_read_at` | 每人一行，进入关注流时 upsert |
| `t_conversation` | `low_user_id`、`high_user_id`、`last_message_id`、`last_message_preview`、`last_message_at`、`low_unread`、`high_unread` | `UNIQUE(low_user_id, high_user_id)`；低/高用户 ID 有序存放 |
| `t_private_message` | `conversation_id`、`sender_id`、`receiver_id`、`content`、`created_at` | 内容非空 ≤ 500 字；索引 `(conversation_id, id)` |

## 验证步骤（人工冒烟）

完整步骤见 [quickstart.md](./quickstart.md)，核心链路：

1. 双账号 A/B 互相关注 → 好友列表互见、主页显示「好友」与「发私信」。
2. A 发私信 → B 导航「消息」角标 + 会话未读 +1 → B 打开会话未读清零并回复 → A 看到回复。
3. A 取消关注 B → 好友解除、无法再发送新私信；历史会话只读。
4. A 关注 B 后 B 发新帖 → A 小圈导航出现红点 → A 打开小圈「关注」Tab 红点消失，刷新不复现。
5. B 在 A 关注前发布的旧帖不触发红点；取关后 B 再发帖不触发。
6. 越权与边界：未登录 401；非参与者访问会话 404；空白/超长消息 400；关注自己 400。
7. 数据库确认 4 张新表结构与 `house_design.sql` 一致，存量表未变更。

## Complexity Tracking

> 无违例，本节留空。
