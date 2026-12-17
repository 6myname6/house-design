# Research: 高并发关注动态流与点赞计数改造

**Date**: 2026-12-17 | **Spec**: [spec.md](./spec.md)

## 决策记录

### 1. 推拉结合与阈值动态判定

- **Decision**: 发帖时统计作者当前粉丝数（`SELECT COUNT(*) FROM t_follow WHERE followee_id = ?`，走 `idx_followee`），与可配置阈值 `app.feed.fanout-threshold`（默认 `100000`，本地/测试可通过环境变量调低）比较；不超过阈值 → `t_post.delivery_mode = 0`（PUSH 写扩散），超过 → `delivery_mode = 1`（PULL 读扩散）。判定结果固化到帖子，之后阈值调整或粉丝数变化只影响新帖，不回溯。
- **Rationale**: 满足图片「阈值按粉丝量动态定」与「普通用户写扩散、超大 V 读扩散」；固化到帖子使同一帖子只有一种分发方式，读链路无需猜测，避免阈值变化造成重复或丢失。
- **Alternatives considered**:
  - 读时动态比较作者当前粉丝数：阈值或粉丝数变化会让旧帖分发方式漂移，混合时间线可能重复/漏帖。
  - 全量写扩散：千万粉丝账号发帖产生千万级 ZADD 写放大，内存与耗时不可接受。
  - 全量读扩散：普通作者帖子读取时需 JOIN 关注表与帖子表，读放大明显，失去收件箱价值。

### 2. 收件箱结构、score 与游标分页

- **Decision**: Redis ZSet `feed:inbox:{userId}`，`member = postId`（字符串），`score = 发布时间毫秒`（由 `t_post.created_at` 秒级时间 × 1000 得到，与 `t_follow_feed_read.last_read_at` 对齐）。写入后 `ZREMRANGEBYRANK feed:inbox:{userId} 0 -(maxSize+1)` 保留最新 `app.feed.inbox-max-size`（默认 1000）条。分页使用 `ZREVRANGEBYSCORE` 按 `score` 倒序、`LIMIT 0 pageSize`，游标为 `"<score>:<postId>"`（Base64URL 可选，契约层保持明文可读 `score:postId`，服务端严格校验格式与范围）。同一秒多条帖子 score 相同，按 `postId` 倒序作为次级排序：读取时多取同分候选，过滤 `score == cursorScore && postId >= cursorPostId` 的成员，保证不重不漏。
- **Rationale**: ZSet 天然去重、按发布时间排序、支持按分数范围分页与容量裁剪；游标不依赖 offset，翻页期间新帖写入不影响已加载页之后的基准；score 与已读水位同源，便于计算未读。
- **Alternatives considered**:
  - 页码 + `total`：ZSet 按排名分页在推/拉合并后无法与 DB 拉取结果稳定对齐，`total` 也无法低成本准确计算。
  - List：只能按索引范围读取，无法按时间分数范围翻页，且去重需额外判断。
  - MySQL 收件箱表：千万级写入仍压 DB，违背引入 Redis ZSet 的初衷。
  - score 编码 `时间 * 1e6 + postId`：`postId` 超过 1e6 后精度丢失或越界；用 `(score, postId)` 游标 + 同分过滤更稳妥。

### 3. 扇出可靠性：事务 outbox + RocketMQ + 断点续跑

- **Decision**: `PostServiceImpl.postApost` 在同一 `@Transactional` 中插入 `t_post`（含 `delivery_mode`）与（仅 PUSH）插入 `t_feed_outbox`（`status=PENDING`，`cursor_follower_id=0`）。`FeedOutboxRelay` 定时（默认 1s）扫描 `status IN (PENDING, SENT 超时)` 且 `next_retry_at <= now` 的任务，发送 `feed-fanout-topic` 普通消息 `{outboxId, postId, authorId, createdAt}`，发送成功置 `SENT`；消费失败或超时未 `DONE` 由中继重发。`FeedFanoutConsumer` 先校验帖子存在且 `delivery_mode=0`，再循环：`SELECT follower_id FROM t_follow WHERE followee_id=? AND follower_id > ? ORDER BY follower_id LIMIT ?`（走新增 `idx_followee_follower`），对每批粉丝 pipeline 执行 `ZADD feed:inbox:{followerId} score postId` + 裁剪，更新 `t_feed_outbox.cursor_follower_id = 本批最大 follower_id`；拉完置 `DONE`。消息重投时从 `cursor_follower_id` 继续，`ZADD` 同 member/score 幂等。
- **Rationale**: 解决「帖子已提交但 MQ 发送失败」导致粉丝收件箱永久缺失；outbox 同时充当分页进度表，消费中断可续跑；重复投递幂等。
- **Alternatives considered**:
  - 请求线程内同步遍历粉丝写 ZSet：发帖接口耗时随粉丝数线性增长，超时与失败不可控。
  - 事务提交后直接发 MQ、不落 outbox：进程崩溃或 MQ 抖动即丢任务，无法补偿。
  - 仅 MQ 重试、不记进度：千万粉丝分页消费中途失败只能从头重扫，浪费且延长恢复时间。
  - 用 Redis 记录进度：Redis 重启/淘汰后进度丢失；outbox 落 MySQL 更可靠。

### 4. 超大 V 读扩散、关注/取关与删帖语义

- **Decision**:
  - 拉取作者集合：`feed:pull_authors:{userId}` Set 保存当前用户关注的、采用读扩散的作者 ID。关注时按作者粉丝数与阈值判断是否加入，取关时移除；缓存缺失时从 DB 重建（查询当前用户关注且存在 `delivery_mode=1` 帖子的作者，或按阈值计算关注作者）。`FeedTierSyncJob` 定时处理作者粉丝数跨越阈值的情况，分页更新其粉丝的集合。
  - 读链路：同时取收件箱 ZSet 一页与拉取作者帖子一页（`t_post WHERE user_id IN (pullAuthors) AND delivery_mode=1 AND (created_at, id) < cursor ORDER BY created_at DESC, id DESC LIMIT pageSize`，走 `idx_user_mode_created`），按 `postId` 去重后按 `(createdAt DESC, id DESC)` 合并排序，截取 `pageSize`，计算 `nextCursor`/`hasMore`（任一来源还有剩余即为 true）。
  - 关注回填：关注时把被关注者最近 `app.feed.backfill-post-limit`（默认 50）条帖子按原 score 写入关注者收件箱（普通作者）；大 V 走拉取天然可见历史帖。回填帖 score 低于当前已读水位，因此不触发红点。
  - 取关清理：取关时从收件箱中移除该作者的帖子（读取收件箱成员 → 批量查作者 → `ZREM`）；并移除 `feed:pull_authors`。
  - 删帖：读链路按页内 `postId` 批量回表，缺失的帖子过滤掉；未读统计对候选做存在性过滤（或对未读数量设上限展示，按产品口径 99+ 封顶）；不在删帖时广播千万收件箱。
- **Rationale**: 读时合并保证大 V 不写扩散；关注回填保持既有「关注后可看历史帖」验收；取关/删帖在读链路与关注事件上收敛，避免再次写放大。
- **Alternatives considered**:
  - 关注时不回填、读时对所有关注作者回源 DB：普通作者也退化为拉模式，失去写扩散意义。
  - 取关/删帖时广播清理消息：又是一次大范围扇出，且与收件箱写入竞争。
  - 拉取作者集合每次读时从 `t_follow` 全量计算：关注数大时每次读都扫关注表，缓存集合更稳。

### 5. 未读红点口径

- **Decision**: 复用 `t_follow_feed_read(user_id, last_read_at, last_read_post_id)` 作为已读水位。仅当 `GET /api/posts/following` **不带游标**（首次加载）时推进水位：`last_read_at = 请求开始时刻`，`last_read_post_id = 当前最大帖子 ID`（保留既有 upsert 逻辑）；带游标翻页不写水位。未读数 = 推模式：`ZCOUNT feed:inbox:{userId}` 中 score 大于水位（`last_read_at` 毫秒）的成员数，同分再按 `postId > last_read_post_id` 过滤；拉模式：对 `feed:pull_authors:{userId}` 中作者统计 `delivery_mode=1` 且发布时间晚于水位的现存帖子数。两路相加返回 `feedUnread`。
- **Rationale**: 与既有「进入关注流即已读、刷新不复现」口径一致；水位不随翻页漂移；推模式未读用 ZCOUNT 避免 JOIN 大表，拉模式作者数量少、走索引 COUNT 可控。
- **Alternatives considered**:
  - 维护 `feed:unread:{userId}` 计数器在扇出时 INCR、打开时清零：读写竞争下可能丢增量或重复计数，且删帖/取关需补偿；水位派生天然自愈。
  - 保留原 `countFeedUnread` JOIN 统计：关注数与帖子量增长后每次角标轮询都扫大表，正是本次要消除的瓶颈。

### 6. 点赞实时计数：Lua 原子切换 + 惰性回填

- **Decision**:
  - 键：`like:count:{postId}`（String，实时计数）、`like:user:{userId}`（Set，用户已赞帖子 ID）、`like:version:{postId}`（String，计数变更版本）、`like:flush:scheduled:{postId}`（防抖标记，TTL = 延迟秒数 + 缓冲）、`like:hot`（ZSet，最近被操作的帖子，供对账扫描）。
  - 切换流程：①校验帖子存在（不存在 404）；②缓存回填：`like:count` 不存在时用 `SETNX` 写入 `t_post.like_count`（避免并发覆盖）；`like:user:{userId}` 不存在时从 `t_post_like WHERE user_id=?` 批量 `SADD` 回填（带加载标记/短锁防并发重复回填）；③执行 `like_toggle.lua`：`SISMEMBER like:user:{userId} postId` → 已赞则 `SREM` + `DECR like:count`（下限 0，用 `GREATEST` 逻辑在 Lua 判断），未赞则 `SADD` + `INCR`；同时 `INCR like:version:{postId}`、`ZADD like:hot now postId`；返回 `{liked, count, version}`；④发送顺序消息落库（见决策 7）；⑤调度延迟回写（见决策 8）；⑥返回 `LikeResult{likeCount, liked}`。
- **Rationale**: 单条 Lua 在 Redis 单线程内原子完成「用户态切换 + 计数增减 + 版本递增」，并发点赞不丢不重；惰性回填让冷帖首次访问可用，无需预热全量数据。
- **Alternatives considered**:
  - `GET` 判断再 `INCR/DECR`：多命令非原子，并发切换会丢计数或状态错乱。
  - 点赞计数放 DB 原子更新：热点帖同一行锁竞争严重，正是当前瓶颈。
  - 每帖维护用户 Set（`like:post_users:{postId}`）：百万赞帖子单 Key 过大（大 Key），且列表页 `likedByMe` 需要按用户查；按用户维护 Set 更均衡。

### 7. 点赞关系有序落库

- **Decision**: 点赞切换成功后发送 `like-relation-topic` 顺序消息，消息体 `{postId, userId, liked, version, occurredAt}`；Producer 使用 `syncSendOrderly(topic, payload, String.valueOf(userId))`（key = userId，保证同一用户所有点赞/取消点赞进入同一队列）；Consumer 使用 `@RocketMQMessageListener(consumeMode = ConsumeMode.ORDERLY)`，按 `liked` 执行 `INSERT IGNORE INTO t_post_like(post_id, user_id) VALUES (?, ?)` 或 `DELETE FROM t_post_like WHERE post_id=? AND user_id=?`。消费异常向上抛出触发重试（顺序消费模式下当前队列暂停，避免后续消息越过失败消息）。发送失败先重试 2 次，仍失败则降级同步执行同样的 DB 写入（复用幂等 SQL），并记录告警日志；DB 同步也失败时回滚 Redis 切换（反向 Lua）并抛 503，保证不留下「Redis 已变、DB 未落」的静默丢失。
- **Rationale**: 同一用户先赞后取消若并发落库可能先删后插导致最终「已赞」；顺序消息 + 同队列串行 + 幂等 SQL 保证最终状态与最后一次操作一致，重复投递也不出错。
- **Alternatives considered**:
  - 普通并发消息：消费乱序会破坏最终点赞关系。
  - 每条点赞同步写 `t_post_like`：虽然简单，但热点帖写入压力回到 DB；降级路径仍保留该能力。
  - 消费端按时间戳比较新旧：需要额外查询当前记录版本，复杂度高于顺序消息。

### 8. 计数延迟回写（防抖 + 绝对写回）

- **Decision**: 每次点赞切换后尝试 `SET like:flush:scheduled:{postId} 1 NX EX <delay+5>`；仅首次成功时发送 RocketMQ 延迟消息到 `like-count-flush-topic`（延迟级别可配置，默认 10s），消息体 `{postId, version}`。`LikeCountFlushConsumer` 消费时：读取 `like:version:{postId}` 与 `like:count:{postId}`，若版本已变化则取最新值；执行 `UPDATE t_post SET like_count = ? WHERE id = ?`（绝对写回，天然幂等）；随后执行 `like_flush_release.lua`：若当前 version == 本次写入的 version，则 `DEL like:flush:scheduled:{postId}`；否则保留标记并再发送一条延迟消息（确保回写期间的新变化不会漏掉）。若 `t_post` 已删除，直接清理防抖标记。
- **Rationale**: 合并高频点赞的写库次数；绝对写回避免 delta 重试重复累加；版本号防止「读到旧值写回覆盖新值」与「回写期间新变化被漏掉」。
- **Alternatives considered**:
  - 每次点赞同步更新 `t_post.like_count`：热点行竞争回到 DB。
  - 累计 delta 后 `GETDEL` 再 `+delta`：DB 写失败会丢 delta，且重试重复累加。
  - 只依赖对账不延迟回写：DB 冗余计数长时间滞后，冷数据/回源读会展示旧值。

### 9. 定时对账：以数据库点赞关系为最终事实

- **Decision**: `LikeReconcileJob` 按 `app.feed.like-reconcile-interval-ms`（默认 60s）执行，使用 Redis 分布式锁 `like:reconcile:lock`（`SET NX PX`）防多实例重复。扫描 `like:hot` 中最近 `app.feed.reconcile-hot-window-hours`（默认 24h）内被操作过的帖子（分页处理），对每个帖子：记录操作前 `like:version`，查询 `SELECT COUNT(*) FROM t_post_like WHERE post_id = ?`（最终事实），对比 `t_post.like_count` 与 Redis `like:count`；若版本未变化则修正 `t_post.like_count = count` 与 `like:count = count`；若版本已变化（期间有新点赞）则跳过本轮，等待下一轮，避免把正在进行的操作改错。修正记录 `log.warn`（postId、dbCount、redisCount、relationCount）。同时支持清理 `like:hot` 中过期的成员。
- **Rationale**: 关系表 `t_post_like` 是点赞的唯一事实来源；Redis 重启/AOF 丢秒、延迟消息丢失、降级同步偏差都能在一个周期内自愈；版本保护避免对账与并发点赞打架。
- **Alternatives considered**:
  - 以 Redis 计数为最终事实：Redis 持久化/淘汰会永久丢赞。
  - 以 `t_post.like_count` 为最终事实：冗余计数本身可能漂移，无法发现真实点赞关系错误。
  - 全表扫描对账：帖子量大时成本高；只扫近期热帖集合，冷帖在回源读时用关系表/冗余值即可。

### 10. 故障降级与「不丢」保证

- **Decision**:
  - Redis 不可用：`FeedServiceImpl` 捕获连接异常回退既有 DB 查询（`IN (followingIds)` 页码/游标兼容实现）并记录 `warn`；点赞回退既有 `PostServiceImpl` 同步事务链路（写 `t_post_like` + 原子更新 `like_count`，返回 DB `COUNT(*)`），保证功能可用。
  - MQ 不可用：outbox 任务保留 `PENDING` 由中继重试；点赞顺序消息重试后降级同步写关系表。
  - 全链路失败：返回 `BusinessException(503, "服务繁忙，请稍后重试")`（HTTP 200 + body.code=503），不静默成功。
  - RocketMQ 持久化：Compose 中 broker 使用持久化存储目录并配置 `flushDiskType=SYNC_FLUSH`，降低单机宕机丢消息概率；Redis 已启用 `--appendonly yes`。
- **Rationale**: 高并发改造不能以牺牲可用性与数据完整性为代价；降级路径复用既有已验证实现，风险最低。
- **Alternatives considered**:
  - 依赖 Redis/MQ 高可用集群：超出单机 Compose 部署范围，且仍需代码级降级兜底。
  - 失败直接报错不降级：缓存/MQ 抖动会放大为社区核心功能不可用。

### 11. RocketMQ 接入与运维

- **Decision**: `deploy/docker-compose.yml` 新增 `rocketmq-namesrv`（`apache/rocketmq:5.3.1`，`sh mqnamesrv`，端口 9876）与 `rocketmq-broker`（同镜像，`sh mqbroker -n rocketmq-namesrv:9876 -c /home/rocketmq/conf/broker.conf`，挂载 `deploy/rocketmq/broker.conf`，开启自动创建 Topic/订阅组、`flushDiskType=SYNC_FLUSH`、持久化 store 卷）；backend 增加 `ROCKETMQ_NAME_SERVER=rocketmq-namesrv:9876` 与 `depends_on: rocketmq-broker`。`application.yml` 增加 `rocketmq.name-server: ${ROCKETMQ_NAME_SERVER:localhost:9876}`、`rocketmq.producer.group: house-design-producer` 与 `app.feed.*` 配置（阈值、收件箱容量、回填条数、分页大小、延迟秒数、对账周期/热窗口）。Topic 与消费组：`feed-fanout-topic` / `feed-fanout-consumer`、`like-relation-topic` / `like-relation-consumer`、`like-count-flush-topic` / `like-count-flush-consumer`。依赖优先 `rocketmq-spring-boot-starter:2.3.x`；Phase 2 首个任务先做编译与启动验证，若与 Spring Boot 3.2.5 存在 Jakarta/自动装配不兼容，退回 `rocketmq-client:5.x` 手写 Producer/Consumer 配置，消息契约与业务代码不变。
- **Rationale**: 原生支持普通消息（扇出）、顺序消息（点赞关系）、延迟消息（计数回写）与消费组重试；Compose 编排符合项目单机部署方式；依赖版本先验证避免踩 Spring Boot 3 兼容坑。
- **Alternatives considered**:
  - 引入 Kafka/RabbitMQ：同样新增中间件，但延迟消息/顺序队列语义需额外插件或自建。
  - 不引入 MQ、用 Redis 代替队列：无法可靠支撑重试、顺序与延迟消息，且图片需求明确要求 RocketMQ。

### 12. 关注流接口契约与前端改造

- **Decision**: `GET /api/posts/following` 请求参数改为 `cursor`（可选，格式 `"<score>:<postId>"`）与 `pageSize`（默认 20，夹紧 1–50）；响应改为 `FeedPageResult<PostResponse> { records, nextCursor, hasMore }`，不再返回 `total`。首次加载（无 `cursor`）推进已读水位；携带 `cursor` 仅翻页。前端 `frontend/src/api/post.js` 增加游标参数，`Community.vue` 关注 Tab 改为「加载更多」/滚动加载并展示 `hasMore`，全部 Tab 仍走 `GET /api/posts` 页码分页。帖子列表/详情/未读汇总响应字段不变。
- **Rationale**: 游标是推/拉合并与实时写入下保证不重不漏的必要契约；同步更新前端与文档，避免旧 `total` 语义误导；全部帖子分页不受影响，控制改动面。
- **Alternatives considered**:
  - 保留 `pageNum` 与 `total`：无法准确计算且合并分页不稳定。
  - 新增 `/api/feed/following` 并保留旧接口：两套维护面与两套前端逻辑，超出必要复杂度。

### 13. 迁移与回滚

- **Decision**: DDL 增量：`t_feed_outbox` 新建；`t_post` 加列与索引、`t_follow`/`t_post_like` 加索引；`house_design.sql` 更新建表定义并追加新表，存量库按 `data-model.md` 增量 DDL 手动执行（先加列/索引，再发布代码）。回滚：代码回退到旧实现即可恢复旧查询/同步点赞链路；新增列/索引与 `t_feed_outbox` 向后兼容保留（不删数据）；Redis 键与 MQ 主题可留存清理。上线后先验证关注流与点赞核心链路，再观察对账日志与 outbox 积压。
- **Rationale**: 增量 DDL 与旧代码兼容，回滚成本低；符合项目「手工维护 SQL + 文档同步」约定。
- **Alternatives considered**:
  - 一次性删改旧表结构：回滚困难且影响存量数据；禁止。
