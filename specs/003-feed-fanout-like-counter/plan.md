# Implementation Plan: 高并发关注动态流与点赞计数改造

**Branch**: `003-feed-fanout-like-counter` | **Date**: 2026-12-17 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/003-feed-fanout-like-counter/spec.md`

## Summary

把当前「关注流 = `t_post.user_id IN (关注列表)` 页码分页 + 读时 JOIN 计未读」「点赞 = 事务内写 `t_post_like` + 原子改 `t_post.like_count` + `COUNT(*)`」两条数据库直连链路，升级为面向高并发的推拉结合架构：

1. **关注流（推拉结合）**：作者发帖时按粉丝量与可配置阈值判定分发模式并固化到 `t_post.delivery_mode`。普通作者走写扩散（推）：发帖同事务登记 `t_feed_outbox`，定时中继投递 RocketMQ 普通消息，消费端按 `(followee_id, follower_id)` 索引分页拉取粉丝列表，批量 `ZADD` 写入每个粉丝的 Redis ZSet 收件箱（`feed:inbox:{userId}`，score = 发布时间，容量上限裁剪），进度写回 outbox 以支持断点续跑；超大 V 走读扩散（拉）：不写粉丝收件箱，粉丝读取时按 `feed:pull_authors:{userId}` 实时查询并合并。读接口升级为游标分页（`score:postId`），推/拉两路合并去重排序；首次加载（无游标）推进 `t_follow_feed_read` 已读水位并清零红点，翻页不改水位；未读 = 推模式收件箱水位差 + 拉模式帖子水位差。
2. **点赞计数（缓存实时 + 异步落库 + 有序 + 对账）**：`POST /api/posts/{postId}/like` 通过 Redis Lua 原子切换 `like:user:{userId}` 集合成员与 `like:count:{postId}` 计数，立即返回实时 `likeCount/liked`；同事务外发 RocketMQ **顺序消息**（key = userId）到 `like-relation-topic`，消费端按用户顺序幂等写 `t_post_like`（`INSERT IGNORE` / `DELETE`）；同时用版本号 + 防抖标记发送 **延迟消息** 到 `like-count-flush-topic`，消费端把 Redis 最新计数绝对写回 `t_post.like_count`；定时对账任务以 `t_post_like` 的 `COUNT(*)` 为最终事实，修正 `t_post.like_count` 与 Redis 计数。
3. **降级与可靠性**：Redis 不可用时关注流回退既有数据库查询、点赞回退既有同步写库；MQ 发送失败时重试并降级同步落库；outbox 未完成任务由中继重发、消费端幂等续跑；全部失败返回业务错误（503），不静默丢数据。

## Technical Context

**Language/Version**: JDK 17（Spring Boot 3.2.5）+ JavaScript（Vue 3.5 / Vite 5）

**Primary Dependencies**: 既有 Spring Web / MyBatis-Plus / Spring Data Redis（`StringRedisTemplate`）/ Jakarta Validation / Lombok；**新增** `org.apache.rocketmq:rocketmq-spring-boot-starter:2.3.x`（Phase 2 首任务验证与 Spring Boot 3.2.5 兼容性；若不兼容则退回 `org.apache.rocketmq:rocketmq-client:5.x` 手动装配 Producer/Consumer，契约不变）；前端不新增依赖。

**Storage**:
- MySQL 8：新增 `t_feed_outbox`；`t_post` 增加 `delivery_mode` 与组合索引；`t_follow` 增加 `(followee_id, follower_id)` 索引；`t_post_like` 增加 `user_id` 索引。
- Redis 7：新增 ZSet/Set/String/Lua 键（`feed:inbox:{userId}`、`feed:pull_authors:{userId}`、`like:count:{postId}`、`like:user:{userId}`、`like:version:{postId}`、`like:flush:scheduled:{postId}`、`like:hot`、`like:reconcile:lock`）。
- RocketMQ：新增 `feed-fanout-topic`、`like-relation-topic`（顺序）、`like-count-flush-topic`（延迟）与对应消费者组；Docker Compose 新增 namesrv + broker。
- COS 不涉及。

**Testing**: 后端 `mvn clean test`（新增游标编解码、分发模式判定等纯逻辑单元测试）；前端 `npm run build`；端到端与故障场景按 [quickstart.md](./quickstart.md) 人工冒烟（含并发压测脚本）。

**Target Platform**: Web（Chrome/Edge/Safari 近两版本），Docker Compose 单机部署（新增 RocketMQ 服务）。

**Project Type**: Web application（`backend/` + `frontend/` 全栈单体）

**Performance Goals**: 关注流首页 P95 < 300ms；点赞切换 P95 < 150ms（Redis Lua + MQ 异步）；扇出按粉丝分页批量 pipeline，可水平扩展消费者；单页列表 SQL ≤ 5 条且无 N+1；大 V 发帖不产生随粉丝量线性增长的收件箱写入。

**Constraints**: 不改变帖子列表/详情/评论/全部帖子分页等既有接口字段；关注流接口按契约升级为游标分页并同步更新前端；业务错误保持 HTTP 200 + `body.code` 非 200；MQ/Redis 地址与阈值全部走环境变量；日志不输出敏感信息；新增依赖仅限需求指定的消息中间件客户端。

**Scale/Scope**: 目标支持千万粉丝级大 V 的读扩散与普通作者（粉丝数 ≤ 阈值）的写扩散；单帖点赞万级并发、1000 并发验证；预计新增/修改后端约 25 个文件、前端 3 个文件、部署 3 个文件、文档 5 处。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则 | 门禁要求 | 本方案落实 | 结论 |
| --- | --- | --- | --- |
| I. 文档先行，契约单一事实源 | 先改 `docs/` 再写代码，接口三段式与 DTO 逐字一致 | Phase 1 先更新 `docs/需求文档.md`（新增 C-13 与 N-? 性能口径、§1.3 技术栈）、`docs/接口文档.md`（§9.8 关注流游标契约、§5.6 点赞语义与失败码、§9.12 未读来源说明）、`docs/数据库设计.md`（新表/索引/Redis 键）、`docs/部署文档.md`（RocketMQ 服务与环境变量）、`docs/TODO.md`；SQL 与 DTO 同步 | PASS |
| II. 分层与职责单一 | Controller 收参/调 Service/包 Result；DTO 不复用实体；禁止跨层 | `PostController` 仅改入参与返回 DTO；扇出、消费、计数、对账分别落 `FeedService`/`FeedFanoutService`/`LikeCounterService` + 独立 Consumer/Job；请求/响应/MQ 消息均用 DTO，不暴露实体 | PASS |
| III. 安全与隐私默认从严 | 归属取 `UserContext`；不存在与越权统一 404；禁止 null 表达失败；日志脱敏 | 关注流与点赞均取当前登录用户；点赞前校验帖子存在否则 404；非法游标 400；Lua key 只由服务端拼接（ID 为 Long）；日志只记 postId/userId/outboxId；环境变量注入 MQ/Redis 配置 | PASS |
| IV. 可验证的交付门禁 | `mvn clean test` + `npm run build`；真实样例 | 末尾任务执行测试与构建，按 quickstart 完成推/拉/并发点赞/故障/对账冒烟；接口文档给出真实请求响应样例 | PASS |
| V. 克制演进 | 不擅自新增依赖/大重构/改无关文件 | **违例（已登记 Complexity Tracking）**：需求明确要求引入 RocketMQ、Redis ZSet/INCR、新表与关注流游标契约变更；已尽量复用既有 `t_post_like`/`t_follow_feed_read` 与既有分层，评论点赞、全部帖子分页不动 | **违例（已论证）** |

**Post-Phase-1 复核**：设计未引入越权路径与硬编码密钥；新增表仅 `t_feed_outbox` 一张，其余为索引/列增量；Redis 键与 MQ 主题均已登记到 data-model 与部署文档任务；五条原则中 I–IV 通过，V 的违例为需求直接驱动并已给出被否方案，无未论证违例。

## 关键取舍

| 取舍点 | 选择 | 为什么 | 被否方案 |
| --- | --- | --- | --- |
| 推/拉阈值判定 | 发帖时统计作者粉丝数，与 `app.feed.fanout-threshold` 比较，结果固化到 `t_post.delivery_mode` | 阈值可配置、按粉丝量动态判定；固化后阈值调整/粉丝量变化不回溯，避免同一帖子两路重复或丢失 | 读时动态判断：阈值变化会让旧帖分发方式漂移，合并去重复杂 |
| 收件箱存储 | Redis ZSet `feed:inbox:{userId}`，score = 发布时间毫秒，member = postId；容量上限裁剪 | ZSet 天然按时间排序、支持范围分页与去重；裁剪控制内存 | List：无按分数范围查询；DB 收件箱表：千万级写入压力仍在 DB |
| 扇出可靠性 | 发帖同事务写 `t_feed_outbox`，定时中继投递 MQ；消费端分页拉粉丝并回写 `cursor_follower_id` 断点续跑 | 解决「DB 成功、MQ 失败」丢任务；重试幂等、可续跑；避免请求线程同步扇出 | 请求内直接发 MQ：事务与消息不一致；仅 MQ 无 outbox：消息丢失无法补偿 |
| 游标分页 | `cursor = "<score>:<postId>"`，按 `(score, postId)` 倒序；同分用 postId 次级排序 | 翻页期间新帖插入不影响后续页；推/拉合并可用同一游标推进 | 页码分页：合并两路来源时 offset 不稳定且 `total` 难以准确计算 |
| 关注历史帖语义 | 关注时回填对方最近 N 条帖子到收件箱（原 score），大 V 走拉取天然可见；历史帖 score 低于已读水位不计红点 | 保持「关注后可看到对方历史帖子」的既有体验，同时不误触发红点 | 不回填：新关注用户看不到历史帖，破坏既有验收 |
| 取关/删帖清理 | 取关时从收件箱移除该作者帖子；删帖时读链路批量回表过滤已删帖 | 关注流与未读口径正确；删帖无需再广播千万收件箱 | 删帖广播删除：又一次写放大；读时不过滤：展示已删帖 |
| 点赞原子切换 | Redis Lua 同时切换 `like:user:{userId}` 与 `like:count:{postId}`，Lua 内递增版本号 | 单线程原子保证并发不丢不重；版本号用于延迟回写与对账防覆盖 | 先 GET 再 INCR：并发竞态丢计数；仅 DB 原子更新：热点行瓶颈 |
| 点赞关系有序落库 | RocketMQ 顺序消息（key = userId），消费端 `INSERT IGNORE` / `DELETE` 幂等 | 同一用户点赞/取消点赞严格按序，最终状态与最后操作一致；有序队列失败挂起避免乱序 | 普通消息：并发消费可能先删后插导致最终状态错误 |
| 计数延迟回写 | 版本号 + `like:flush:scheduled:{postId}` 防抖，延迟消息消费时把 Redis 最新计数绝对写回 `t_post.like_count` | 合并高频点赞写库；绝对写回天然幂等；版本变化时重排延迟消息不漏最新值 | 每次点赞同步改 DB：热点行瓶颈；增量 delta 回写：重试易重复累加 |
| 对账最终事实 | 定时任务以 `t_post_like` 的 `COUNT(*)` 为准，修正 DB 冗余计数与 Redis 计数；带分布式锁与版本保护 | 关系表是点赞的唯一事实来源；缓存重启/AOF 丢秒、回写失败都能自愈 | 以 Redis 为准：Redis 丢数据即永久丢赞；以 `t_post.like_count` 为准：冗余计数本身可能漂移 |
| 缓存/消息故障降级 | Redis 不可用 → 回退既有数据库查询/同步点赞；MQ 发送失败 → 重试后同步写 DB；全部失败抛 503 | 保证「不丢」优先于「快」；降级路径复用已有实现，改动可控 | 直接报错：核心功能不可用；静默吞错：丢赞 |
| 关注流契约 | 升级 `GET /api/posts/following` 为 `cursor/pageSize` + `FeedPageResult{records,nextCursor,hasMore}`；前端关注 Tab 改加载更多 | 游标分页与推拉合并是正确性前提；同步改前端与接口文档，避免旧 `total` 误导 | 保留页码并返回近似 total：契约失真；新增接口并存：多一套维护面 |
| 评论点赞 | 本期不改，沿用既有同步实现 | 需求聚焦 Feed 流与帖子热度；控制影响面，符合克制演进 | 一并改造：范围膨胀，任务与回归成本翻倍 |

## Project Structure

### Documentation (this feature)

```text
specs/003-feed-fanout-like-counter/
├── spec.md              # 需求规格（已产出）
├── plan.md              # 本文件
├── research.md          # Phase 0 技术决策记录
├── data-model.md        # Phase 1 数据模型（MySQL 变更 + Redis 键 + MQ 主题）
├── contracts/
│   ├── feed-api.md      # Phase 1 对外接口契约（关注流游标、点赞、未读汇总）
│   └── mq-events.md     # Phase 1 内部消息契约（扇出/点赞关系/计数回写）
├── quickstart.md        # 端到端验证与故障/并发冒烟步骤
├── tasks.md             # 任务拆解（/speckit-tasks 产出）
└── checklists/
    └── requirements.md  # 需求质量清单（已产出）
```

### Source Code (repository root)

```text
backend/src/main/java/com/housedesign/
├── controller/
│   └── PostController.java                 # 关注流改为 cursor/pageSize + FeedPageResult
├── Service/
│   ├── PostService.java + impl/PostServiceImpl.java   # 发帖登记 outbox、点赞委托、列表点赞态读缓存
│   ├── FeedService.java + impl/FeedServiceImpl.java   # 关注流合并、未读、关注回填/取关清理
│   ├── FeedFanoutService.java + impl/FeedFanoutServiceImpl.java  # 分发模式判定、outbox 中继
│   ├── LikeCounterService.java + impl/LikeCounterServiceImpl.java # Lua 切换、缓存回填、延迟回写调度
│   └── impl/FollowServiceImpl.java         # 关注/取关触发回填/清理与拉取作者集合维护
├── consumer/
│   ├── FeedFanoutConsumer.java             # 扇出消息消费（分页拉粉丝、批量 ZADD）
│   ├── LikeRelationConsumer.java           # 顺序消息消费（t_post_like 幂等落库）
│   └── LikeCountFlushConsumer.java         # 延迟消息消费（计数绝对回写 DB）
├── job/
│   ├── FeedOutboxRelay.java                # @Scheduled outbox 扫描/重发
│   ├── FeedTierSyncJob.java                # 阈值/拉取作者集合同步
│   └── LikeReconcileJob.java               # @Scheduled 对账修复
├── config/
│   └── FeedProperties.java                 # app.feed.* 配置绑定
├── common/
│   └── FeedCursorCodec.java                # 游标编解码与校验（final 静态工具）
├── entity/          Post.java（+deliveryMode）/ FeedOutbox.java
├── mapper/          FeedOutboxMapper.java / FollowMapper.java（分页粉丝）/ PostLikeMapper.java（INSERT IGNORE 等）
└── dto/
    ├── message/     FeedFanoutMessage.java / LikeRelationMessage.java / LikeCountFlushMessage.java
    └── response/    FeedPageResult.java

backend/src/main/resources/
├── application.yml / application-prod.yml  # rocketmq + app.feed.* 配置
├── scripts/like_toggle.lua                 # 点赞原子切换 Lua
├── scripts/like_flush_release.lua          # 版本校验释放防抖标记 Lua
└── db/house_design.sql                     # 建表定义更新 + t_feed_outbox

frontend/src/
├── api/post.js                             # 关注流游标请求封装
└── views/Community.vue                     # 关注 Tab 游标「加载更多」；点赞响应同步

deploy/
├── docker-compose.yml                      # 新增 rocketmq-namesrv / rocketmq-broker 与 backend 环境变量
├── rocketmq/broker.conf                    # broker 配置
└── .env.example（如存在）                  # 新增环境变量示例

docs/
├── 需求文档.md / 接口文档.md / 数据库设计.md / 部署文档.md / TODO.md
```

**Structure Decision**: 沿用既有 `Controller → Service + impl → Mapper` 分层与 `common` 横切约定；新增 `consumer/` 与 `job/` 两个横切包承载消息消费与定时任务，避免把 MQ 监听/调度逻辑塞进 Controller 或 Service；所有 Redis 键与 Lua 脚本集中由 `LikeCounterServiceImpl`/`FeedServiceImpl` 管理，键名常量收口；前端仅改接口封装与社区页关注 Tab，不改视觉体系。

## 接口设计摘要（详见 contracts/feed-api.md）

| 接口 | 变更 | 说明 |
| --- | --- | --- |
| `GET /api/posts/following` | 契约升级 | 请求 `cursor`（可选，`<score>:<postId>`）+ `pageSize`（默认 20，夹紧 1–50）；响应 `FeedPageResult{records, nextCursor, hasMore}`；无游标时推进已读水位；非法游标 400；Redis 不可用回退既有数据库查询 |
| `POST /api/posts/{postId}/like` | 语义升级、结构不变 | 响应仍为 `LikeResult{likeCount, liked}`；计数实时来自 Redis，关系有序异步落库；帖子不存在 404；全部降级失败 503 |
| `GET /api/posts`、`GET /api/posts/{id}` | 结构不变 | `likeCount` 优先读 Redis 回源 DB；`likedByMe` 优先读 Redis 用户点赞集合回源 DB |
| `GET /api/notifications/summary` | 结构不变 | `feedUnread` 改为推/拉两路水位差计算；`followUnread/messageUnread` 不变 |

## 数据模型摘要（详见 data-model.md）

| 对象 | 关键变更 |
| --- | --- |
| `t_post` | 新增 `delivery_mode TINYINT NOT NULL DEFAULT 0`（0 推 / 1 拉）；新增 `KEY idx_user_mode_created (user_id, delivery_mode, created_at, id)` |
| `t_follow` | 新增 `KEY idx_followee_follower (followee_id, follower_id)` 支撑扇出分页拉粉丝 |
| `t_post_like` | 新增 `KEY idx_user_id (user_id)` 支撑用户点赞集合回填 |
| `t_feed_outbox` | 新增表：`post_id` 唯一、`author_id`、`delivery_mode`、`status`、`cursor_follower_id`、`retry_count`、`next_retry_at`、`last_error`、时间戳 |
| Redis 键 | `feed:inbox:{userId}` ZSet、`feed:pull_authors:{userId}` Set、`like:count:{postId}`、`like:user:{userId}` Set、`like:version:{postId}`、`like:flush:scheduled:{postId}`、`like:hot` ZSet、`like:reconcile:lock` |
| MQ 主题 | `feed-fanout-topic`（普通）、`like-relation-topic`（顺序，key=userId）、`like-count-flush-topic`（延迟） |

## 验证步骤（人工冒烟）

完整步骤见 [quickstart.md](./quickstart.md)，核心链路：

1. `docker compose up -d --build` 启动 MySQL/Redis/PostgreSQL/RocketMQ 等；执行增量 DDL。
2. 普通作者写扩散：A 关注 B → B 发帖 → `ZRANGE feed:inbox:{A}` 出现帖子 → A 关注流可见、红点出现；首次打开红点清零；游标翻页期间 B 再发帖不重不漏。
3. 超大 V 读扩散：调低阈值使 B 成为大 V → B 发帖不写 A 收件箱但 A 关注流可见；普通作者 C 帖子与 B 帖子按时间合并、分页不重不漏。
4. 点赞实时与有序：并发点赞/同一用户连点 → 返回计数正确；等待延迟回写后 `t_post.like_count` 与缓存一致；`t_post_like` 最终状态与最后操作一致。
5. 对账与降级：篡改缓存/冗余计数 → 对账周期内修复为 `t_post_like` 的 `COUNT(*)`；停止 Redis/MQ 验证降级路径与 503 兜底。
6. 回归：全部帖子/我的帖子/详情/评论接口字段不变；`mvn clean test` 与 `npm run build` 通过。

## Complexity Tracking

> 宪法原则 V「不擅自新增依赖/大重构」存在需求直接驱动的违例，登记如下：

| Violation | Why Needed | Simpler Alternative Rejected Because |
| --- | --- | --- |
| 新增 RocketMQ 客户端依赖与 Compose 的 namesrv/broker 服务 | 图片需求明确要求：扇出写投递、分页消费写收件箱、延迟消息回写计数、顺序消息保证同用户点赞有序；RocketMQ 原生覆盖普通/延迟/顺序三类消息与消费重试 | ①仅用 Spring `@Async` + `@Scheduled` + DB 轮询：无顺序消息、无延迟消息、无消费组水平扩展与重试语义，无法满足「同一用户点赞有序」「延迟回写」「千万粉丝扇出」；②Redis Stream：可做消费组但不原生提供延迟消息与顺序队列语义，需自建大量补偿逻辑；③引入 Kafka/RabbitMQ：同样新增依赖且不更贴合图片需求 |
| 新增 `t_feed_outbox` 表与 Redis 多类键 | 保证发帖扇出任务与帖子同事务不丢、消费可续跑；收件箱与点赞实时计数需要缓存结构 | 不建 outbox 直接发 MQ：事务提交与消息发送无法原子，MQ 故障即丢扇出任务；不落 Redis：无法满足高并发实时计数与 ZSet 收件箱 |
| 关注流接口升级为游标分页（破坏旧响应 `total`） | 推/拉合并时间线与翻页期间数据变化下，游标是保证不重不漏的正确方案 | 保留 `pageNum + total`：offset 分页在混合来源与实时写入下会重复/遗漏，且 `total` 无法低成本准确计算；同时保留新旧两套接口：维护面与联调成本更高 |
