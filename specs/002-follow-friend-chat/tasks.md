---

description: "Task list for 关注、好友与好友私信"
---

# Tasks: 关注、好友与好友私信

**Input**: Design documents from `/specs/002-follow-friend-chat/`

**Prerequisites**: [plan.md](./plan.md)（必需）、[spec.md](./spec.md)、[research.md](./research.md)、[data-model.md](./data-model.md)、[contracts/social-api.md](./contracts/social-api.md)

**Tests**: 规格未要求新增自动化测试；验证以 `mvn clean test`、`npm run build` 与 [quickstart.md](./quickstart.md) 的双账号人工冒烟为准，不额外创建测试文件。

**Organization**: 任务按用户故事分组，US1 完成即构成可演示 MVP（关注闭环）。

**协作约定**: 后端 Java 代码由用户手写，助手只提供思路与 10 行以内片段并负责审查（`AGENTS.md`）；前端代码与 `docs/` 文档可由助手直接实现。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 可与其他任务并行（不同文件、无依赖）
- **[Story]**: 归属用户故事（US1/US2/US3/US4）
- 每条任务给出准确文件路径

## Path Conventions

- 后端：`backend/src/main/java/com/housedesign/`、`backend/src/main/resources/db/`
- 前端：`frontend/src/`
- 文档：`docs/`

---

## Phase 1: 文档先行（Setup）

**Purpose**: 按宪法原则 I，先把需求、接口契约、数据库设计与部署变更写进 `docs/`，再动代码。

- [x] T001 [P] 在 `docs/需求文档.md` 新增「3.8 社交模块（R）」：R-1 关注（含被关注者关注通知）、R-2 好友（互关自动成为/取关自动解除）、R-3 好友私信、R-4 关注动态红点与关注流；同步更新 §1.3 技术栈说明与 §6 关键流程口径
- [x] T002 [P] 在 `docs/接口文档.md` 新增「9. 社交与私信」章节（13 个接口含关注通知列表，严格三段式：基本信息 → 请求参数 → 响应数据 + 请求/响应样例），字段与 `contracts/social-api.md` 逐字一致；同步更新文首目录
- [x] T003 [P] 在 `docs/数据库设计.md` 新增 4 张表（`t_follow`、`t_follow_feed_read`、`t_conversation`、`t_private_message`）表结构、表结构总览、ER 图与注意事项，字段与 `data-model.md` 一致
- [x] T004 [P] 在 `docs/TODO.md` 登记本特性任务清单与状态（进行中），在 `docs/部署文档.md` 变更记录补充「新增 4 张表，存量库需执行增量 DDL」说明

**Checkpoint**: 文档契约定稿，可据此实现

---

## Phase 2: Foundational（阻塞性前置）

**Purpose**: 4 张新表、实体/Mapper、DTO 与前端路由/API 骨架，必须先于任何用户故事完成。

- [ ] T005 在 `backend/src/main/resources/db/house_design.sql` 末尾追加 4 张表 `CREATE TABLE IF NOT EXISTS` DDL，字段/索引/约束严格对齐 `data-model.md`（`t_follow.uk_follower_followee` 与 `is_read TINYINT NOT NULL DEFAULT 0`、`t_follow_feed_read.user_id` 主键 + `last_read_post_id` 同秒水位、`t_conversation.uk_pair` 与 `low_unread/high_unread`、`t_private_message.content VARCHAR(500) NOT NULL` 与 `idx_conversation_id`）；本地库已执行增量 DDL 与 `ALTER TABLE t_follow_feed_read ADD COLUMN last_read_post_id`，部署库待执行
- [x] T006 [P] 新建实体 `backend/src/main/java/com/housedesign/entity/Follow.java`、`FollowFeedRead.java`、`Conversation.java`、`PrivateMessage.java`，字段与 `data-model.md` 逐字对应，类与字段注释齐全
- [x] T007 [P] 新建 Mapper `backend/src/main/java/com/housedesign/mapper/FollowMapper.java`（含按 `data-model.md` 语义统计关注动态未读的 `@Select` 方法）、`FollowFeedReadMapper.java`、`ConversationMapper.java`、`PrivateMessageMapper.java`
- [x] T008 [P] 新建请求 DTO `backend/src/main/java/com/housedesign/dto/request/SendMessageRequest.java`：`content` 使用 `@NotBlank` + `@Size(max=500)`，约束对齐 `data-model.md` `t_private_message.content`
- [x] T009 [P] 新建响应 DTO `backend/src/main/java/com/housedesign/dto/response/UserProfileResponse.java`、`UserSummaryResponse.java`、`FollowStatusResponse.java`、`FriendResponse.java`、`FollowNotificationResponse.java`，字段与 `contracts/social-api.md` 一致并附字段注释
- [x] T010 [P] 新建响应 DTO `backend/src/main/java/com/housedesign/dto/response/ConversationResponse.java`、`ConversationDetailResponse.java`、`PrivateMessageResponse.java`、`NotificationSummaryResponse.java`，字段与 `contracts/social-api.md` 一致并附字段注释
- [x] T011 [P] 新建 `frontend/src/api/social.js`：封装 `getUserProfile`、`followUser`、`unfollowUser`、`listFollowers`、`listFollowing`、`listUserPosts`、`listFriends`
- [x] T012 [P] 新建 `frontend/src/api/message.js`：封装 `listConversations`、`getConversation`、`sendMessage`、`getNotificationSummary`
- [x] T013 [P] 在 `frontend/src/router/index.js` 新增路由：`/users/:id` → `views/UserProfile.vue`、`/messages` → `views/Messages.vue`、`/messages/:peerId` → `views/Chat.vue`（均为二级页，保留顶部导航）
- [x] T014 新建 `frontend/src/stores/notification.js`：Pinia store 维护 `followUnread`、`feedUnread`、`messageUnread` 与 `totalUnread`（消息入口角标 = `messageUnread + followUnread`），提供 `refresh()`（调 `getNotificationSummary`，失败静默）与 `reset()`；在 `frontend/src/stores/user.js` 的 `clearSession/logout` 中调用 `reset()`

**Checkpoint**: 表结构、基础类与前端骨架就绪，用户故事可并行开工

---

## Phase 3: User Story 1 - 关注与取消关注（P1）🎯 MVP

**Goal**: 用户可在公开主页关注/取消关注他人，查看关注/粉丝数、关注/粉丝列表与对方帖子；作者入口可进入主页。

**Independent Test**: A 从社区帖子作者进入 B 主页并关注 → 按钮/计数/列表即时更新且刷新保持；取消关注还原；关注自己返回 400；不存在的用户返回 404。

- [x] T015 [US1] 新建 `backend/src/main/java/com/housedesign/Service/FollowService.java` 与 `Service/impl/FollowServiceImpl.java`：实现 `follow(userId)` / `unfollow(userId)`（幂等、禁止关注自己 400、用户不存在 404、返回 `FollowStatusResponse`；关注插入捕获 `DuplicateKeyException` 幂等）、`getProfile(userId)`（含 `postCount`/`followerCount`/`followingCount`/`following`/`followedBy`/`friend`/`self`，不返回邮箱/密码）、`listFollowers`/`listFollowing`（分页 + 批量补用户信息与 `following/friend` 态，无 N+1）
- [x] T016 [P] [US1] 新建 `backend/src/main/java/com/housedesign/controller/SocialController.java`：`GET /api/users/{userId}`、`POST /api/users/{userId}/follow`、`DELETE /api/users/{userId}/follow`、`GET /api/users/{userId}/followers`、`GET /api/users/{userId}/following`；Controller 仅收参、夹紧分页参数、委派 Service、包 `Result`
- [x] T017 [US1] 在 `backend/src/main/java/com/housedesign/Service/PostService.java` 与 `Service/impl/PostServiceImpl.java` 新增 `listPostsByUser(Long userId, int pageNum, int pageSize)`：用户不存在抛 404「用户不存在」，复用 `toResponse` 与批量点赞态查询
- [x] T018 [US1] 在 `backend/src/main/java/com/housedesign/controller/SocialController.java` 新增 `GET /api/users/{userId}/posts`（注入 `PostService` 调用 `listPostsByUser`），返回 `PageResult<PostResponse>`
- [x] T019 [P] [US1] 新建 `frontend/src/views/UserProfile.vue`：读取 `route.params.id` 加载公开主页与帖子分页；展示头像昵称、帖子数/关注数/粉丝数、帖子列表（点击进 `/posts/:id`）；关注按钮（未关注显示「关注」，已关注显示「已关注」且点击二次确认取消，操作后刷新计数与状态）；`self=true` 时隐藏关注按钮；处理不存在（404）/加载失败/空态
- [x] T020 [US1] `frontend/src/views/UserProfile.vue` 增加关注/粉丝列表入口（页签或弹窗，分页加载，条目可跳转 `/users/:id` 并带关注/已关注状态）
- [x] T021 [US1] 在 `frontend/src/views/Community.vue` 与 `frontend/src/views/PostDetail.vue` 让作者头像/昵称可点击跳转 `/users/{userId}`（按钮/卡片点击区域加 `@click.stop` 防误触）；在 `frontend/src/views/Profile.vue` 新增「我的关注」「我的粉丝」入口指向 `/users/{当前用户 ID}`，并在个人信息区展示自己的关注数与粉丝数（复用 `GET /api/users/{userId}`，点击统计数字进入对应列表）

**Checkpoint**: 关注闭环可独立演示，构成 MVP

---

## Phase 4: User Story 2 - 双向关注自动成为好友（P1）

**Goal**: 互相关注自动成为好友，双方好友列表互见、主页显示「好友」并可进入私信；取关自动解除好友。

**Independent Test**: A、B 先后互关 → 双方 `GET /api/users/me/friends` 互见、主页 `friend=true` 并出现「发私信」；任一方取关后好友消失、发消息返回 400。

- [x] T022 [US2] 在 `FollowService.java` 与 `FollowServiceImpl.java` 新增 `isFriend(Long a, Long b)`（双向关注判定）与 `listFriends(int pageNum, int pageSize)`：分页查询互关用户（自定义 SQL 或两步交集查询），批量补用户信息，并关联 `t_conversation` 填 `unreadCount`/`lastMessagePreview`/`lastMessageAt`（无会话返回 0/null）；同时实现关注通知：`follow` 首次插入 `t_follow` 时 `is_read=0`（重复关注幂等不改已读）、`listFollowNotifications(pageNum, pageSize)` 查询 `followee_id=当前用户` 按 `created_at` 倒序分页并批量置 `is_read=1`、`countFollowUnread()` 统计 `followee_id=当前用户 AND is_read=0` 行数
- [x] T023 [US2] 在 `backend/src/main/java/com/housedesign/controller/SocialController.java` 新增 `GET /api/users/me/friends`，返回 `PageResult<FriendResponse>`；确认 `follow/unfollow/getProfile/followers/following` 已正确返回 `friend` 字段（取关后立即为 false）
- [ ] T024 [US2] 在 `frontend/src/views/UserProfile.vue` 增加好友态展示：`friend=true` 显示「好友」标识与「发私信」按钮（跳转 `/messages/{userId}`）；非好友不显示发私信入口；关注/取关/互关刷新后好友态同步更新

**Checkpoint**: 好友关系（互关自动、取关自动解除）可独立演示

---

## Phase 5: User Story 3 - 好友之间相互会话私信（P1）

**Goal**: 好友间可发起会话、查看历史、发送纯文本消息；会话列表展示摘要与未读数，打开会话清零未读；非好友/解除好友不可发送。

**Independent Test**: A 发私信给 B → B 会话列表未读 +1 → B 打开会话未读清零并回复 → A 看到回复；非好友发送返回 400「仅好友之间可以私信」；空白/超长内容 400。

- [x] T025 [US3] 新建 `backend/src/main/java/com/housedesign/Service/MessageService.java` 与 `Service/impl/MessageServiceImpl.java`：
  - `listConversations(pageNum, pageSize)`：查询 `low_user_id=me OR high_user_id=me` 的会话按 `last_message_at` 倒序分页，补对方用户信息、`canSend`（`isFriend`）与本人未读数
  - `getConversation(peerId, pageNum, pageSize)`：校验对方存在 404 / 非本人 400；清零本人未读计数；按页返回消息（page 1 为最新一页，页内按时间正序）；无会话返回空消息
  - `sendMessage(peerId, SendMessageRequest)`：`@Transactional` 校验好友（否则 400「仅好友之间可以私信」）/存在/非本人；查或创建会话（有序用户对，捕获 `DuplicateKeyException` 后重查）；插入消息；原子更新 `last_message_*` 与接收方未读 +1；返回 `PrivateMessageResponse`
- [x] T026 [US3] 新建 `backend/src/main/java/com/housedesign/controller/MessageController.java`：`GET /api/conversations`、`GET /api/conversations/{peerId}`、`POST /api/conversations/{peerId}/messages`（`@RequestBody @Valid SendMessageRequest`）；Controller 仅收参/夹紧分页/委派/包 `Result`
- [ ] T027 [P] [US3] 新建 `frontend/src/views/Messages.vue`：顶部 Tab「会话」/「好友」/「关注通知」（支持 `?tab=friends|follows` 初始定位）；会话列表展示头像昵称、最后消息摘要、时间、未读数，点击进入 `/messages/{peerId}`；好友列表展示好友并可直接「发私信」；「关注通知」Tab 调用 `listFollowNotifications` 展示「xxx 关注了你」+ 关注时间 + 回关按钮，进入该 Tab 后刷新 `notification` store（`followUnread` 清零）；空态/加载/错误重试；进入页面与轮询后刷新 `notification` store
- [ ] T028 [P] [US3] 新建 `frontend/src/views/Chat.vue`：读取 `route.params.peerId` 调 `getConversation` 加载历史（页内正序，自己消息靠右、对方靠左，纯文本插值渲染）；输入框发送（空白禁用、`maxlength=500`，发送成功追加消息并清空，失败保留草稿）；`friend=false` 时禁用输入并提示「对方已不是你的好友」；「加载更早」翻页；每 5 秒轮询最新一页按 `id` 去重合并并刷新 `notification` store；返回消息列表入口
- [ ] T029 [US3] 在 `frontend/src/views/Profile.vue` 新增「我的好友」入口跳转 `/messages?tab=friends`；确认 `Messages.vue`/`Chat.vue` 与 `UserProfile.vue`「发私信」入口联调可用

**Checkpoint**: 好友私信闭环可独立演示（未读在会话列表与聊天页可见）

---

## Phase 6: User Story 4 - 关注的用户发帖站内红点提示（P1）

**Goal**: 关注对象发布新帖后，左侧「小圈」导航出现红点；小圈新增「关注」Tab 展示关注对象帖子，进入后红点清零并持久化；消息入口展示私信未读角标。

**Independent Test**: A 关注 B（B 已有旧帖）→ 无红点；B 发新帖 → A 小圈导航出现红点 → A 打开小圈「关注」Tab → 红点消失、刷新不复现；B 再发帖红点重现；A 取关后 B 发帖不再触发。

- [x] T030 [US4] 在 `FollowService.java` 与 `FollowServiceImpl.java` 新增 `countFeedUnread()`（按 `t_follow.created_at` 与 `t_follow_feed_read.last_read_at` 统计未读，排除本人帖子）与 `markFeedRead()`（upsert `last_read_at`）；在 `PostService.java` 与 `PostServiceImpl.java` 新增 `followingPostList(pageNum, pageSize)`（先 `markFeedRead()`，再按关注用户集合分页查询帖子并复用 `toResponse` 与批量点赞态，空关注返回空页）
- [x] T031 [US4] 在 `backend/src/main/java/com/housedesign/controller/PostController.java` 新增 `GET /api/posts/following`；新建 `backend/src/main/java/com/housedesign/controller/NotificationController.java`：`GET /api/notifications/summary` 聚合 `followUnread`（`FollowService.countFollowUnread()`）、`feedUnread` 与 `messageUnread`（`MessageService` 新增 `countUnreadTotal()`），`GET /api/notifications/follows` 调 `FollowService.listFollowNotifications(pageNum, pageSize)` 返回 `PageResult<FollowNotificationResponse>`（请求即置已读）
- [ ] T032 [US4] 在 `frontend/src/layout/TabBar.vue` 新增「消息」导航项（`/messages`，未读数角标取 `notification.totalUnread = messageUnread + followUnread`）与「小圈」导航红点（`feedUnread > 0`）；挂载时立即刷新 `notification` store，并每 10–15 秒及路由切换时刷新（卸载时清理定时器）
- [ ] T033 [US4] 在 `frontend/src/api/post.js` 新增 `listFollowingPosts(pageNum, pageSize)`；在 `frontend/src/views/Community.vue` 新增「全部 / 关注」Tab 切换：「关注」Tab 调用 `listFollowingPosts` 并复用现有帖子卡片/分页/评论交互，加载完成后刷新 `notification` store（红点清零）；「全部」Tab 行为与既有逻辑不变

**Checkpoint**: 关注动态红点与关注信息流闭环可演示

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 安全复核、构建验证与端到端冒烟。

- [ ] T034 [P] 安全与边界自查：确认新接口全部经 `JwtInterceptor`；会话/消息按参与者校验、非参与者统一 404；关注自己/私信自己/空白超长消息/非好友发送均返回明确业务错误；日志只含 `userId/peerId/messageId` 不含消息正文与敏感信息；前端消息按纯文本插值；无新增依赖与硬编码密钥
- [x] T035 后端验证：`cwd=backend` 执行 `mvn clean test`，修复编译/测试问题（报 `NoClassDefFoundError` 时先 `mvn clean compile`）
- [ ] T036 前端验证：`cwd=frontend` 执行 `npm run build`
- [ ] T037 按 [quickstart.md](./quickstart.md) 完成双账号端到端冒烟（关注/好友/私信/红点/越权/边界/存量回归），在交付说明中写明结果；同步更新 `docs/TODO.md` 状态与 `docs/部署文档.md` 变更记录

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1（文档）**：无依赖，最先执行
- **Phase 2（Foundational）**：依赖 Phase 1 契约定稿；阻塞所有用户故事
- **Phase 3（US1）**：依赖 Phase 2；完成后构成 MVP
- **Phase 4（US2）**：依赖 US1 的关注关系与好友判定；可与 US1 前端联调衔接
- **Phase 5（US3）**：依赖 Phase 2 会话/消息表与 `isFriend`；与 US4 可并行开发（不同文件）
- **Phase 6（US4）**：依赖 US1 的关注关系与 US3 的 `MessageService.countUnreadTotal()`（通知汇总）
- **Phase 7（收尾）**：依赖全部故事完成

### Parallel Opportunities

- Phase 1：T001–T004 可并行（不同文档文件）
- Phase 2：T006–T014 中不同文件的实体/Mapper/DTO/API/路由/store 可并行
- Phase 3：T016 与 T017 可并行；T019 前端可与后端并行开发（按契约 mock）
- Phase 5：T027、T028 可并行；与 US4 后端（T030/T031）可并行
- Phase 7：T034 安全自查可与构建验证并行准备

### Suggested MVP Scope

仅完成 **Phase 1 + Phase 2 + Phase 3（US1）** 即可演示「关注/取关 + 公开主页 + 关注/粉丝列表」的最小闭环。
