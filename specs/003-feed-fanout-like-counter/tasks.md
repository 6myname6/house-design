---
description: "Task list for 高并发关注动态流与点赞计数改造"
---

# Tasks: 高并发关注动态流与点赞计数改造

**Input**: Design documents from `/specs/003-feed-fanout-like-counter/`

**Prerequisites**: [plan.md](./plan.md)（必需）、[spec.md](./spec.md)、[research.md](./research.md)、[data-model.md](./data-model.md)、[contracts/feed-api.md](./contracts/feed-api.md)、[contracts/mq-events.md](./contracts/mq-events.md)

**Tests**: 规格未要求完整自动化测试套件；仅补充游标编解码、分发模式判定等纯逻辑单元测试，其余验证以 `mvn clean test`、`npm run build` 与 [quickstart.md](./quickstart.md) 的推/拉、并发、故障、对账人工冒烟为准。

**Organization**: 任务按用户故事分组；US1 完成即构成可演示 MVP（普通作者写扩散 + 游标关注流）。

**协作约定**: 后端 Java 代码由用户手写，助手只提供思路与 10 行以内片段并负责审查（`AGENTS.md`）；`docs/` 文档、前端代码、Compose/配置与 SQL 可由助手直接实现。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 可与其他任务并行（不同文件、无依赖）
- **[Story]**: 归属用户故事（US1/US2/US3/US4）
- 每条任务给出准确文件路径；字段约束以 `data-model.md` / `contracts/` 为唯一事实源

## Path Conventions

- 后端：`backend/src/main/java/com/housedesign/`、`backend/src/main/resources/`
- 前端：`frontend/src/`
- 部署：`deploy/`
- 文档：`docs/`

---

## Phase 1: 文档先行（Setup）

**Purpose**: 按宪法原则 I，先把需求、接口契约、数据库设计、部署与 TODO 写进 `docs/`，再动代码。

- [x] T001 [P] 在 `docs/需求文档.md` 新增 C-13「高并发关注流与点赞计数改造」（需求编号、优先级、状态、说明），在 §1.3 技术栈补充 RocketMQ，在 §6 补充「推拉结合关注流与点赞最终一致」流程口径，并更新 R-4/C-4 的既有描述指向新口径
- [x] T002 [P] 在 `docs/接口文档.md` 更新：§9.8 `GET /api/posts/following` 改为游标分页契约（请求参数 `cursor/pageSize`、响应 `FeedPageResult{records,nextCursor,hasMore}`、错误 400、真实请求/响应样例），§5.6 `POST /api/posts/{postId}/like` 更新语义与 503 失败码，§5.2/§5.3 说明点赞数来源，§9.12 说明 `feedUnread` 新口径；同步目录
- [x] T003 [P] 在 `docs/数据库设计.md` 更新 `t_post`（`delivery_mode` + `idx_user_mode_created`）、`t_follow`（`idx_followee_follower`）、`t_post_like`（`idx_user_id`），新增 §19 `t_feed_outbox` 表结构与表结构总览/ER 图，并在「Redis 键设计」补充 `feed:inbox:*`、`feed:pull_authors:*`、`like:count:*`、`like:user:*`、`like:version:*`、`like:flush:scheduled:*`、`like:hot`、`like:reconcile:lock`
- [x] T004 [P] 在 `docs/部署文档.md` 补充 RocketMQ 服务（namesrv/broker）、`ROCKETMQ_NAME_SERVER`/`FEED_FANOUT_THRESHOLD` 等环境变量、存量库增量 DDL 与变更记录；在 `docs/TODO.md` 登记本特性任务清单与状态（进行中）

**Checkpoint**: 文档契约定稿，可据此实现

---

## Phase 2: Foundational（阻塞性前置）

**Purpose**: 中间件编排、依赖、配置、表结构、实体/Mapper、消息 DTO、Redis 脚本与配置绑定，必须先于任何用户故事完成。

- [x] T005 更新 `deploy/docker-compose.yml` 新增 `rocketmq-namesrv`、`rocketmq-broker` 服务（持久化 store 卷、`flushDiskType=SYNC_FLUSH`、自动建 Topic/订阅组），新增 `deploy/rocketmq/broker.conf`；为 `backend` 注入 `ROCKETMQ_NAME_SERVER`、`FEED_FANOUT_THRESHOLD` 等环境变量并配置 `depends_on`
- [x] T006 在 `backend/pom.xml` 增加 RocketMQ 客户端依赖（首选 `org.apache.rocketmq:rocketmq-spring-boot-starter:2.3.x`），先执行 `mvn clean compile` 验证与 Spring Boot 3.2.5 兼容；若不兼容则改用 `org.apache.rocketmq:rocketmq-client:5.x` 手动装配 Producer/Consumer（保持消息契约不变）
- [x] T007 在 `backend/src/main/resources/application.yml` 与 `application-prod.yml` 增加 `rocketmq.name-server`（`${ROCKETMQ_NAME_SERVER:localhost:9876}`）、`rocketmq.producer.group` 与 `app.feed.*` 配置（`fanout-threshold`、`inbox-max-size`、`backfill-post-limit`、`fanout-page-size`、`outbox-sent-timeout-seconds`、`outbox-max-retry`、`like-flush-delay-level`、`like-reconcile-interval-ms`、`reconcile-hot-window-hours`）；新增 `backend/src/main/java/com/housedesign/config/FeedProperties.java` 绑定 `app.feed.*` 并写注释
- [x] T008 更新 `backend/src/main/resources/db/house_design.sql`：修改 `t_post`/`t_follow`/`t_post_like` 建表定义（字段与索引严格对齐 `data-model.md`），末尾追加 `t_feed_outbox` 的 `CREATE TABLE IF NOT EXISTS`（`uk_post_id`、`idx_status_next_retry`、`status`/`cursor_follower_id` 默认值）；按 `data-model.md` 第四节对本地/部署存量库执行增量 DDL（已核对本地库：`t_post.delivery_mode`、`t_follow.idx_followee_follower`、`t_post_like.idx_user_id`、`t_feed_outbox` 均已生效）
- [x] T009 [P] 新建实体 `backend/src/main/java/com/housedesign/entity/FeedOutbox.java`（字段对齐 `data-model.md` `t_feed_outbox`），在 `backend/src/main/java/com/housedesign/entity/Post.java` 增加 `deliveryMode` 字段；新建 `backend/src/main/java/com/housedesign/dto/response/FeedPageResult.java`（`records/nextCursor/hasMore`）与消息 DTO `backend/src/main/java/com/housedesign/dto/message/FeedFanoutMessage.java`、`LikeRelationMessage.java`、`LikeCountFlushMessage.java`（字段严格对齐 `contracts/mq-events.md`）
- [x] T010 [P] 新建 `backend/src/main/java/com/housedesign/mapper/FeedOutboxMapper.java`；在 `backend/src/main/java/com/housedesign/mapper/FollowMapper.java` 增加按 `(followee_id, follower_id)` 分页查询粉丝的 `@Select` 方法；在 `backend/src/main/java/com/housedesign/mapper/PostLikeMapper.java` 增加 `INSERT IGNORE` 幂等插入、按 `(post_id,user_id)` 删除、按 `post_id` 统计与按 `user_id` 查询帖子 ID 的方法（对应 `data-model.md` `t_post_like.idx_user_id` 与 `uk_post_user`）
- [x] T011 [P] 新建 Redis Lua 脚本 `backend/src/main/resources/scripts/like_toggle.lua`（原子切换 `like:user:{userId}` 与 `like:count:{postId}`、递增 `like:version:{postId}`、`ZADD like:hot`、返回 `{liked,count,version}`）与 `like_flush_release.lua`（版本校验后释放 `like:flush:scheduled:{postId}`），并新建键名/主题常量类 `backend/src/main/java/com/housedesign/common/FeedConstants.java`（`feed:inbox:`、`feed:pull_authors:`、`like:count:`、`like:user:`、`like:version:`、`like:flush:scheduled:`、`like:hot`、`like:reconcile:lock` 与三个 Topic/消费组名）
- [x] T012 [P] 新建 `backend/src/main/java/com/housedesign/common/FeedCursorCodec.java`（`final` 工具类：编码 `score:postId`、解析并校验非法游标抛 400）

**Checkpoint**: 中间件、表结构、配置与基础类就绪，用户故事可并行开工

---

## Phase 3: User Story 1 - 普通作者发帖写扩散与关注流游标浏览（P1）🎯 MVP

**Goal**: 普通作者发帖通过 outbox + RocketMQ 异步写入粉丝收件箱；关注流按游标分页读取收件箱并合并（此时仅推模式），首次加载推进已读水位，红点正确。

**Independent Test**: A 关注 B（普通作者）→ B 发帖 → 等待扇出完成，`feed:inbox:{A}` 出现帖子，A 关注流可见、红点出现 → 首次打开红点清零 → 翻页期间 B 再发帖，旧游标翻页不重不漏。

- [x] T013 [US1] 在 `backend/src/main/java/com/housedesign/Service/PostService.java` 与 `impl/PostServiceImpl.java` 的 `postApost` 中：`@Transactional` 内按 `FeedProperties.fanoutThreshold` 与作者粉丝数判定 `deliveryMode` 写入 `t_post`；PUSH 模式同事务插入 `t_feed_outbox`（`status=0`、`cursor_follower_id=0`）；PULL 模式不写 outbox（分发判定方法供 US2 复用）
- [x] T014 [US1] 新建 `backend/src/main/java/com/housedesign/Service/FeedFanoutService.java` 与 `impl/FeedFanoutServiceImpl.java` 的 outbox 中继方法，并新建 `backend/src/main/java/com/housedesign/job/FeedOutboxRelay.java`（`@Scheduled` 扫描 `PENDING` 与 `SENT` 超时任务，发送 `feed-fanout-topic` 普通消息，成功置 `SENT`，失败按退避更新 `retry_count/next_retry_at/last_error`，超过上限置 `FAILED` 并告警）
- [x] T015 [US1] 新建 `backend/src/main/java/com/housedesign/consumer/FeedFanoutConsumer.java`：`@RocketMQMessageListener(topic=feed-fanout-topic, consumerGroup=feed-fanout-consumer)`，校验帖子存在且 `delivery_mode=0`；循环用 `FollowMapper` 分页查粉丝，pipeline 执行 `ZADD feed:inbox:{followerId} score postId` + `ZREMRANGEBYRANK` 保留 `inbox-max-size`，每批更新 outbox `cursor_follower_id`，结束置 `DONE`；异常抛出重试，重试从游标续跑且 `ZADD` 幂等
- [x] T016 [US1] 新建 `backend/src/main/java/com/housedesign/Service/FeedService.java` 与 `impl/FeedServiceImpl.java`：实现 `followingFeed(String cursor, int pageSize)`（推模式部分：ZSet `ZREVRANGEBYSCORE` 按 `(score,postId)` 游标取页、同分按 postId 过滤、批量回表过滤已删帖、复用 `PostServiceImpl` 响应装配、返回 `FeedPageResult`；无游标时调用 `markFeedRead` 推进水位并记录当前最大帖子 ID，带游标不改水位）；Redis 异常时回退既有数据库关注流查询
- [x] T017 [US1] 在 `backend/src/main/java/com/housedesign/Service/impl/FollowServiceImpl.java` 的 `follow`/`unfollow` 中增加收件箱维护：关注普通作者时回填其最近 `backfill-post-limit` 条帖子（原 score）到关注者收件箱且不影响已读水位；取关时从收件箱移除该作者帖子（读成员 → 批量查作者 → `ZREM`）
- [x] T018 [US1] 在 `backend/src/main/java/com/housedesign/Service/impl/FollowServiceImpl.java` 的 `countFeedUnread` 中改为推模式水位差：按 `t_follow_feed_read` 的 `last_read_at`（换算毫秒 score）与 `last_read_post_id` 统计 `feed:inbox:{userId}` 中水位之后且现存（回表过滤已删）的帖子数；保留原 `FollowMapper.countFeedUnread` 作为 Redis 降级回退
- [x] T019 [US1] 在 `backend/src/main/java/com/housedesign/controller/PostController.java` 更新 `GET /api/posts/following`：新增 `cursor` 可选参数与 `pageSize` 夹紧（1–50，默认 20），返回 `Result<FeedPageResult<PostResponse>>`，非法游标由 Service 抛 400；更新 `PostService` 接口签名
- [x] T020 [US1] 更新 `frontend/src/api/post.js` 封装游标关注流请求；更新 `frontend/src/views/Community.vue` 关注 Tab：首次加载不带游标并刷新通知 store（红点清零），「加载更多」携带 `nextCursor` 追加去重、`hasMore=false` 时结束，加载失败可重试；「全部」Tab 保持原有页码分页
- [x] T021 [P] [US1] 新建单元测试 `backend/src/test/java/com/housedesign/common/FeedCursorCodecTest.java`：覆盖合法游标编码/解析、非法格式、负数/零 ID 抛 400 等边界

**Checkpoint**: 普通作者写扩散 + 游标关注流闭环可独立演示，构成 MVP

---

## Phase 4: User Story 2 - 超大 V 发帖读扩散与混合时间线合并（P1）

**Goal**: 粉丝量超过阈值的作者发帖不写粉丝收件箱，粉丝读取关注流时实时合并其帖子；推/拉两路统一倒序、去重、游标分页；阈值变化不回溯。

**Independent Test**: 调低阈值使 B 成为大 V → B 发帖后 A 收件箱无该帖但关注流可见；普通作者 C 发帖，A 关注流按时间合并两路，分页不重不漏；调回阈值后旧帖分发方式不变。

- [x] T022 [US2] 在 `backend/src/main/java/com/housedesign/Service/impl/PostServiceImpl.java` 中完善 `decideDeliveryMode`：按作者粉丝数与 `FeedProperties.fanoutThreshold` 动态判定并固化到 `t_post.delivery_mode`（PULL 不写 outbox）；确保阈值调整只影响新帖
- [x] T023 [US2] 在 `backend/src/main/java/com/housedesign/Service/impl/FollowServiceImpl.java` 维护 `feed:pull_authors:{userId}` Set：关注时按作者粉丝数/阈值判断加入，取关时移除；缓存缺失时从数据库重建；新建 `backend/src/main/java/com/housedesign/job/FeedTierSyncJob.java` 定时同步作者粉丝量跨越阈值后的拉取作者集合
- [x] T024 [US2] 在 `backend/src/main/java/com/housedesign/Service/impl/FeedServiceImpl.java` 实现读扩散合并：按 `feed:pull_authors:{userId}` 查询 `t_post WHERE user_id IN (...) AND delivery_mode=1 AND (created_at, id) < 游标 ORDER BY created_at DESC, id DESC LIMIT pageSize`（走 `idx_user_mode_created`），与推模式 ZSet 结果按 `postId` 去重、按 `(createdAt DESC, id DESC)` 合并排序、截取 `pageSize`、计算 `nextCursor`/`hasMore`；未读统计在 `countFeedUnread` 中叠加拉模式水位之后现存帖子数
- [x] T025 [US2] 在 `backend/src/main/java/com/housedesign/Service/impl/FollowServiceImpl.java` 的关注回填逻辑中区分分发模式：普通作者回填近期帖子，大 V 依赖拉取可见历史帖不回填；校验关注历史帖不触发红点、取关后不再计入未读

**Checkpoint**: 推拉结合混合时间线可独立验证，阈值动态判定与历史帖口径正确

---

## Phase 5: User Story 3 - 点赞数实时、高并发不丢不重（P1）

**Goal**: 点赞/取消点赞经 Redis Lua 原子切换并实时返回计数；点赞关系经顺序消息按用户有序幂等落库；计数经延迟消息定时绝对回写数据库；列表/详情实时读取点赞数与点赞状态。

**Independent Test**: 并发点赞与同一用户连点返回计数准确；等待延迟回写后 `t_post.like_count` 与缓存一致；`t_post_like` 最终状态与最后操作一致；帖子不存在 404。

- [x] T026 [US3] 新建 `backend/src/main/java/com/housedesign/Service/LikeCounterService.java` 与 `impl/LikeCounterServiceImpl.java` 的 `toggleLike(Long postId)`：校验帖子存在（不存在 404）；惰性回填 `like:count:{postId}`（`SETNX` 取 `t_post.like_count`）与 `like:user:{userId}`（按 `t_post_like` 批量 `SADD`，带加载标记/短锁）；执行 `like_toggle.lua` 原子切换并取回 `{liked,count,version}`；返回 `LikeResult`；实现 `getLikeCounts(postIds)` 与 `getLikedPostIds(userId, postIds)`（Redis 优先、缺失回源 DB 并回填）
- [x] T027 [US3] 在 `backend/src/main/java/com/housedesign/Service/impl/LikeCounterServiceImpl.java` 接入点赞关系顺序消息：`syncSendOrderly("like-relation-topic", message, String.valueOf(userId))` 发送 `LikeRelationMessage`（字段对齐 `contracts/mq-events.md`）；发送失败重试 2 次后降级同步执行幂等 DB 写入；仍失败则执行反向 Lua 回滚 Redis 并抛 `BusinessException(503, "服务繁忙，请稍后重试")`
- [x] T028 [US3] 新建 `backend/src/main/java/com/housedesign/consumer/LikeRelationConsumer.java`：`@RocketMQMessageListener(topic=like-relation-topic, consumerGroup=like-relation-consumer, consumeMode=ConsumeMode.ORDERLY)`，按 `liked` 执行 `PostLikeMapper` 的 `INSERT IGNORE` / `DELETE`，异常抛出触发顺序队列重试
- [x] T029 [US3] 在 `backend/src/main/java/com/housedesign/Service/impl/LikeCounterServiceImpl.java` 实现延迟回写调度：`SET like:flush:scheduled:{postId} 1 NX EX <delay+5>` 成功时发送延迟消息 `LikeCountFlushMessage` 到 `like-count-flush-topic`；新建 `backend/src/main/java/com/housedesign/consumer/LikeCountFlushConsumer.java`：读取最新 `like:version`/`like:count`，`UPDATE t_post SET like_count=? WHERE id=?` 绝对写回，执行 `like_flush_release.lua` 释放或重排延迟消息，帖子不存在时清理标记
- [x] T030 [US3] 在 `backend/src/main/java/com/housedesign/Service/impl/PostServiceImpl.java` 中：`togglePostLike` 委托 `LikeCounterService.toggleLike`（旧同步逻辑保留为降级方法供 US4 使用）；`toResponse`/列表装配改用 `getLikeCounts` 与 `getLikedPostIds` 批量读取实时点赞数与点赞状态（缺失回源 DB），覆盖帖子列表、详情、关注流、用户帖子列表
- [x] T031 [US3] 在 `backend/src/main/java/com/housedesign/controller/PostController.java` 保持 `POST /api/posts/{postId}/like` 路径与 `LikeResult` 响应结构不变，确认 404/503 业务错误经统一异常处理返回；检查 `NotificationController` 无变更
- [x] T032 [US3] 检查 `frontend/src/views/Community.vue`、`frontend/src/views/PostDetail.vue` 与 `frontend/src/api/post.js` 的点赞逻辑：保持乐观更新与失败回滚，使用响应中的实时 `likeCount/liked` 覆盖本地值；确认关注流加载更多与点赞交互互不影响

**Checkpoint**: 点赞实时计数、有序落库、延迟回写闭环可独立验证

---

## Phase 6: User Story 4 - 故障降级、扇出不丢与定时对账（P2）

**Goal**: 定时对账以 `t_post_like` 为最终事实修复计数偏差；outbox 重试与断点续跑可靠；Redis/MQ 故障有明确降级路径；全部失败返回 503 不静默丢数据。

**Independent Test**: 篡改缓存/冗余计数后对账周期内修复；停 MQ/Redis 验证降级与 503；消费中断重启后续跑且收件箱不重复。

- [x] T033 [US4] 新建 `backend/src/main/java/com/housedesign/job/LikeReconcileJob.java`：`@Scheduled` 按 `like-reconcile-interval-ms` 执行，使用 `like:reconcile:lock`（`SET NX PX`）防重；分页扫描 `like:hot` 最近 `reconcile-hot-window-hours` 帖子，以 `t_post_like` 的 `COUNT(*)` 为最终事实，版本未变化时修正 `t_post.like_count` 与 `like:count:{postId}` 并记录修复日志，版本变化则跳过等下一轮；清理过期 `like:hot` 成员
- [x] T034 [US4] 在 `backend/src/main/java/com/housedesign/job/FeedOutboxRelay.java` 完善可靠性：`PENDING` 退避重试、`SENT` 超时重发、超上限置 `FAILED` 并告警日志；在 `FeedFanoutConsumer` 校验 outbox 状态与游标续跑，重复投递幂等；确认帖子删除/模式不符时任务正确收口为 `DONE`（复核现有 `FeedFanoutServiceImpl`/`FeedFanoutConsumer` 已满足，冒烟验证停 broker 重试恢复与游标归零重放幂等）
- [x] T035 [US4] 在 `backend/src/main/java/com/housedesign/Service/impl/FeedServiceImpl.java` 与 `LikeCounterServiceImpl.java` 实现降级：Redis 异常时关注流回退既有数据库查询、未读回退 `FollowMapper.countFeedUnread`、点赞回退旧同步事务链路（写 `t_post_like` + 原子更新 `t_post.like_count`）；MQ 异常走顺序消息降级/outbox 重试；全部失败抛 `BusinessException(503, "服务繁忙，请稍后重试")`；降级/修复日志只含 ID 与计数
- [x] T036 [P] [US4] 补充单元测试 `backend/src/test/java/com/housedesign/Service/impl/FeedDeliveryModeTest.java`（阈值边界：等于阈值走 PUSH、超过走 PULL；阈值变化不影响已判定结果）；检查 `LikeCounterServiceImpl` 的纯逻辑可测性
- [x] T037 [US4] 按 `specs/003-feed-fanout-like-counter/quickstart.md` 第 4 节执行故障与对账冒烟：停 MQ/Redis/消费中断/重复投递/人为制造计数漂移，记录结果并修复 `backend/src/main/java/com/housedesign/job/`、`consumer/`、`Service/impl/` 中发现的问题（实测：对账修复 88888/99999→2 并清理过期热帖；停 Redis 列表/详情/关注流/未读/点赞降级全部 200；停 broker 点赞同步降级落库成功、快照 outbox 重试 2 次后恢复 DONE；游标归零重放收件箱 ZCARD 不变）

**Checkpoint**: 故障场景与最终一致闭环验证通过

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 文档回写、全量验证与交付说明。

- [x] T038 [P] 文档一致性复查：`docs/接口文档.md` 字段与 `FeedPageResult`/`LikeResult` DTO 逐字一致；`docs/数据库设计.md` 与 `house_design.sql`、`data-model.md` 一致；`docs/部署文档.md` 与 `deploy/docker-compose.yml`、`application.yml` 环境变量一致；`docs/TODO.md` 更新任务状态（已修正各文档中 C-13「规划中/待 Phase 2」等过期状态，补齐 `FEED_*` 环境变量表与 C-13 变更记录）
- [x] T039 执行验证：`cwd=backend` 运行 `mvn clean test`（`backend/src/test/java/`）；`cwd=frontend` 运行 `npm run build`（`frontend/`）；按 `specs/003-feed-fanout-like-counter/quickstart.md` 完成推/拉/游标/并发点赞/故障/对账冒烟并记录结果（2026-12-19：`mvn clean test` 33 用例全过；`npm run build` 成功；写扩散/关注回填/游标分页、低阈值读扩散 `delivery_mode=1` 无 outbox + 推拉合并翻页、40 并发点赞最终一致与延迟回写、停 Redis/停 broker 降级、对账修复 88888/99999→2、游标归零重放幂等均通过）
- [x] T040 代码自查 `backend/src/main/java/com/housedesign/`、`frontend/src/`、`deploy/`：无硬编码密钥/内网地址；新增类/方法/字段注释齐全；Controller 未注入 Mapper；日志无敏感信息；未提交构建产物与无关文件（已检索密钥/内网地址模式零命中，Controller 目录无 Mapper 引用，新增类与字段注释齐全，降级/对账日志仅含 ID 与计数）

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1（文档）**: 无依赖，先完成
- **Phase 2（基础）**: 依赖 Phase 1 定稿；阻塞全部用户故事
- **Phase 3（US1）**: 依赖 Phase 2；MVP
- **Phase 4（US2）**: 依赖 Phase 2，可与 US1 部分并行，但合并读链路依赖 T016/T019 的 `FeedServiceImpl`/`FeedPageResult`
- **Phase 5（US3）**: 依赖 Phase 2，可与 US1/US2 并行开发（点赞链路与关注流相对独立）
- **Phase 6（US4）**: 依赖 US1/US2/US3 主链路完成
- **Phase 7（收尾）**: 依赖所有故事完成

### User Story Dependencies

- **US1（P1）**: 依赖 Foundational，无其他故事依赖；构成 MVP
- **US2（P1）**: 依赖 Foundational；混合合并需在 US1 读链路基础上扩展
- **US3（P1）**: 依赖 Foundational；可独立验证点赞链路，不依赖 US1/US2
- **US4（P2）**: 依赖 US1/US2/US3 的 outbox、消费与计数实现

### Within Each User Story

- 文档 → 表/配置/基础类 → 服务/消费者/任务 → Controller → 前端 → 验证
- 顺序消息/延迟消息消费端需与生产端消息契约（`contracts/mq-events.md`）一致后再联调

### Parallel Opportunities

- T001–T004 文档可并行
- T009–T012 基础类可并行
- T021、T036 测试可与对应实现并行准备
- US1（T013–T021）与 US3（T026–T032）可由不同人并行推进（不同文件/链路）
- T038 文档复查可与 T039 验证并行准备

---

## Implementation Strategy

### MVP First（US1）

1. 完成 Phase 1 文档与 Phase 2 基础设施
2. 完成 Phase 3（US1）：普通作者发帖写扩散 + 游标关注流 + 红点
3. 按 quickstart 第 1 节验证并演示

### Incremental Delivery

1. Phase 1 + Phase 2 → 地基就绪
2. US1 → 验证普通作者写扩散与游标关注流（MVP）
3. US2 → 验证大 V 读扩散与推拉合并
4. US3 → 验证点赞实时计数、有序落库与延迟回写
5. US4 → 验证故障降级、outbox 续跑与定时对账
6. Phase 7 → 文档回写、全量测试与构建

### 后端协作提示

- 后端 Java 任务（T009–T037 中涉及 Java 的部分）由用户手写，助手按任务顺序提供思路、关键片段（≤10 行）并审查；前端、文档、SQL、Compose、配置与 Lua 脚本可由助手直接完成。
- 每完成一个用户故事执行一次 `mvn clean test`，前端改动后执行 `npm run build`。

---

## Notes

- `[P]` 任务 = 不同文件、无依赖，可并行
- 每个用户故事可独立完成与验证
- 字段约束以 `data-model.md` 与 `contracts/` 为唯一事实源，任务不重复抄写约束
- 提交信息用中文动词短语，单次提交只做一件事；只提交任务相关文件
