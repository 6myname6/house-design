---
description: "Task list for 热点帖子缓存与缓存三防（穿透 / 击穿 / 雪崩）"
---

# Tasks: 热点帖子缓存与缓存三防（穿透 / 击穿 / 雪崩）

**Input**: Design documents from `/specs/004-post-cache-hotspot/`

**Prerequisites**: [plan.md](./plan.md)（必需）、[spec.md](./spec.md)、[research.md](./research.md)、[data-model.md](./data-model.md)、[contracts/post-cache-api.md](./contracts/post-cache-api.md)

**Tests**: 规格未要求完整自动化测试套件；补充布隆哈希/判定、TTL 抖动、单飞合并、熔断状态机、本地缓存逻辑过期等纯逻辑单元测试，其余以 `mvn clean test` 与 [quickstart.md](./quickstart.md) 的穿透/击穿/雪崩/一致性/降级人工冒烟为准。

**Organization**: 任务按用户故事分组；US1 完成即构成可演示 MVP（详情缓存 + 写后失效一致）。

**协作约定**: 后端 Java/配置代码由用户手写，助手只提供思路、关键提示与 10 行以内片段并负责审查（`AGENTS.md` / 宪法）；`docs/` 文档、测试脚本与 `specs/` 文档可由助手直接实现。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 可与其他任务并行（不同文件、无依赖）
- **[Story]**: 归属用户故事（US1/US2/US3/US4/US5）
- 每条任务给出准确文件路径；字段约束以 `data-model.md` / `contracts/post-cache-api.md` 为唯一事实源

## Path Conventions

- 后端：`backend/src/main/java/com/housedesign/`、`backend/src/main/resources/`
- 文档：`docs/`
- 不涉及前端与数据库表结构

---

## Phase 1: 文档先行（Setup）

**Purpose**: 按宪法原则 I，先把需求、接口行为说明、Redis 键设计、部署配置与 TODO 写进 `docs/`，再动代码。

- [x] T001 [P] 在 `docs/需求文档.md` 新增 C-14「热点帖子缓存与缓存三防」（编号、优先级、状态 🚧、说明含穿透/击穿/雪崩/一致性/降级要点），新增 N-11 性能/可用性指标（热点详情 P95 < 50ms、普通缓存命中 P95 < 80ms、不存在 ID 压测 DB 回源下降 ≥ 95%、500 并发回源 1 次），在 §6 补充「热点帖子缓存读写与失效闭环」流程口径
- [x] T002 [P] 在 `docs/接口文档.md` §5.3 `GET /api/posts/{id}` 的三段式响应数据/备注中补充：基础数据走多级缓存的说明、`likedByMe`/`likeCount` 实时语义不变、ID `<= 0` 按 404 处理、过载降级业务错误样例 `{"code":503,"message":"系统繁忙，请稍后再试"}`；不改请求参数与成功响应结构
- [x] T003 [P] 在 `docs/数据库设计.md`「Redis 键设计」新增 `post:detail:{postId}`、`post:null:{postId}`、`post:rebuild:lock:{postId}`、`post:bloom`、`post:hot:rank` 五个键（类型、值、TTL、写入方、用途），并补充内部广播主题 `post-cache-evict-topic` 说明
- [x] T004 [P] 在 `docs/部署文档.md` 补充 `POST_CACHE_*` 环境变量清单与默认值、RocketMQ 广播主题说明（自动建 Topic/订阅组，无需新增服务）；在 `docs/TODO.md` 登记本特性任务清单与状态（待开始/进行中）

**Checkpoint**: 文档契约定稿，可据此实现

---

## Phase 2: Foundational（阻塞性前置）

**Purpose**: 配置绑定、常量、缓存 DTO、消息 DTO、布隆过滤器、熔断器、锁脚本与 Service 接口，必须先于任何用户故事完成。

- [x] T005 [P] 在 `backend/src/main/resources/application.yml` 与 `application-prod.yml` 增加 `app.post-cache.*` 全部配置项（字段与默认值严格对齐 `data-model.md` §6，环境变量兜底）；新建 `backend/src/main/java/com/housedesign/config/PostCacheProperties.java`（`@ConfigurationProperties(prefix="app.post-cache")`，所有字段带中文注释；对非法配置做启动失败或收敛告警）
- [x] T006 [P] 新建 `backend/src/main/java/com/housedesign/common/PostCacheConstants.java`：命中层级常量（`LOCAL/REDIS/NULL/BLOOM/DB/DEGRADE_LOCAL/DEGRADE_DB`）、失效原因（`DELETE_POST/COMMENT_ADDED/COMMENT_REPLIED/COMMENT_DELETED`）、Redis 键前缀（`post:detail:`、`post:null:`、`post:rebuild:lock:`、`post:bloom`、`post:hot:rank`）、广播主题与消费组（`post-cache-evict-topic`、`post-cache-evict-consumer`）
- [x] T007 [P] 新建 `backend/src/main/java/com/housedesign/dto/cache/PostBaseCache.java`（字段严格对齐 `data-model.md` §2，带中文注释，标注与 `PostResponse` 基础字段的映射关系）与 `backend/src/main/java/com/housedesign/dto/message/PostCacheEvictMessage.java`（`postId/reason/timestamp`）
- [x] T008 [P] 新建 `backend/src/main/java/com/housedesign/common/PostBloomFilter.java`：基于 `StringRedisTemplate` Bitmap（`SETBIT/GETBIT`）+ Hutool `HashUtil.murmur64` 多盐哈希实现 `add(Long postId)`、`mightContain(Long postId)`、`rebuild(List<Long> postIds)`；读写异常 fail-open 返回 true 并记 warn；提供分批重建使用的批量写入能力
- [x] T009 [P] 新建 `backend/src/main/java/com/housedesign/common/PostCacheCircuitBreaker.java`：线程安全的简单熔断状态机（CLOSED → 连续失败达阈值 → OPEN 窗口 `redis-circuit-open-seconds` → 半开探测 → 成功 CLOSED / 失败重新 OPEN），提供 `allowRequest()`、`recordSuccess()`、`recordFailure()` 与状态变更日志
- [x] T010 [P] 新建释放锁 Lua 脚本 `backend/src/main/resources/scripts/post_rebuild_unlock.lua`（比对 value 再 DEL，见 `data-model.md` §1.1）；新建 `backend/src/main/java/com/housedesign/Service/PostCacheService.java` 接口（`getBasePost(Long postId)`、`evictAfterCommit(Long postId, String reason)`、`addToBloom(Long postId)`、`recordHotRead(Long postId)`、`recordHotInteraction(Long postId, int weight)`、`removeLocalHot(Long postId)` 等带注释方法）

**Checkpoint**: 配置、常量、DTO、布隆、熔断、锁脚本与接口就绪，用户故事可并行开工

---

## Phase 3: User Story 1 - 帖子详情缓存加速与写后失效一致（P1）🎯 MVP

**Goal**: 详情基础数据走 Redis 缓存（本地热点层在 US3 接入），响应与改造前逐字段一致；删帖/评论写操作在事务提交后失效缓存并广播，保证不返回已删帖与过期评论数。

**Independent Test**: 两次访问同一帖第二次命中 Redis；删帖后立即 404；发表评论后 `commentCount` 立即更新；`likedByMe` 不串用户。

- [x] T011 [US1] 新建 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 的缓存读写骨架：用 Spring 注入的 `ObjectMapper` 序列化/反序列化 `PostBaseCache`；实现 `getBasePost(Long postId)` 的 Redis 读路径（`post:detail:{id}` 命中返回；未命中先走回源逻辑，空值/布隆在 US2 接入）；实现回填方法（写入 `post:detail:{id}`，TTL = `detail-ttl-seconds + random(0, ttl-jitter-seconds)`，使用 `ThreadLocalRandom`）与日志 `postCache hit=REDIS/DB`
- [x] T012 [US1] 在 `backend/src/main/java/com/housedesign/Service/impl/PostServiceImpl.java` 的 `getPostDetail(Long id)` 接入缓存：`base = postCacheService.getBasePost(id)`；`base == null` 抛既有 404；用 `base` 字段 + `likeCounterService` 实时 `likeCount/likedByMe` 装配 `PostResponse`（`comments` 固定空数组）；确认响应字段、时间格式、404 文案与改造前逐字一致
- [x] T013 [US1] 在 `backend/src/main/java/com/housedesign/Service/impl/PostServiceImpl.java` 写路径接入提交后失效：`deletePost`（`DELETE_POST`）、`commentApost`（`COMMENT_ADDED`）、`replyComment`（`COMMENT_REPLIED`）、`delComment`（`COMMENT_DELETED`）在数据库写入完成后调用 `postCacheService.evictAfterCommit(postId, reason)`；`postApost` 插入成功后调用 `postCacheService.addToBloom(postId)`（失败仅 warn 不影响发帖）
- [x] T014 [US1] 在 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 实现 `evictAfterCommit`：用 `TransactionSynchronizationManager.isSynchronizationActive()` 判断，在 `afterCommit` 执行否则立即执行；动作 = `DEL post:detail:{id}` + `DEL post:null:{id}` + 移除本机本地条目（US3 接入）+ 发送 `post-cache-evict-topic` 广播消息（`PostCacheEvictMessage`，发送异常仅 warn）；日志 `postCache evict postId=... reason=...`
- [x] T015 [US1] 新建 `backend/src/main/java/com/housedesign/consumer/PostCacheEvictConsumer.java`：`@RocketMQMessageListener(topic="post-cache-evict-topic", consumerGroup="post-cache-evict-consumer", messageModel=MessageModel.BROADCASTING)`，消费后调用 `postCacheService.removeLocalHot(postId)`；消息解析失败或处理异常记 warn 并确认消费（不阻塞广播）
- [x] T016 [P] [US1] 新建单元测试 `backend/src/test/java/com/housedesign/dto/cache/PostBaseCacheSerializationTest.java`：验证 `PostBaseCache` 序列化/反序列化字段无丢失（含 `images` 空列表、`authorAvatar=null`、`createdAt` 格式与接口响应一致），以及 `commentCount` 字段保留

**Checkpoint**: 详情 Redis 缓存 + 写后失效 + 广播闭环可独立演示，构成 MVP

---

## Phase 4: User Story 2 - 防缓存穿透（P1）

**Goal**: 非法 ID 直接 404；布隆过滤器拦截一定不存在的 ID 并支持启动重建；数据库不存在写短时空值缓存；已删帖残留位由空值缓存与写失效兜底。

**Independent Test**: `0/-1` 直接 404 且无缓存写入；随机不存在 ID 压测 DB 回源大幅下降；重复不存在 ID 第二次命中空值；重启后布隆自动重建不误杀存在帖子。

- [x] T017 [US2] 在 `backend/src/main/java/com/housedesign/Service/impl/PostServiceImpl.java` 的 `getPostDetail(Long id)` 入口增加 `id == null || id <= 0` 直接抛 404（文案不变），不调用缓存服务
- [x] T018 [US2] 在 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 实现穿透防护：读链路顺序为本地（US3）→ 布隆 `mightContain`（false 直接返回 null，日志 `hit=BLOOM`）→ Redis 详情 → Redis 空值 `post:null:{id}`（命中返回 null，日志 `hit=NULL`）→ 回源 DB；回源不存在时写 `post:null:{id}="1"`，TTL = `null-ttl-seconds + random(0, null-jitter-seconds)`；回源存在时写详情缓存；回源成功后记录热度（`recordHotRead`，US3 消费）
- [x] T019 [US2] 新建 `backend/src/main/java/com/housedesign/job/PostBloomInitJob.java`（或 `ApplicationRunner`）：启动后分批 `SELECT id FROM t_post`（每批 1000，走 `PostMapper` 新增方法或 `selectObjs`）调用 `PostBloomFilter.rebuild`；失败记 warn 不阻塞启动；新建单元测试 `backend/src/test/java/com/housedesign/common/PostBloomFilterTest.java` 覆盖多盐哈希位分布、写入后必判存在、异常 fail-open（可用 Mockito mock `StringRedisTemplate`）

**Checkpoint**: 穿透三层防护可独立验证

---

## Phase 5: User Story 3 - 防缓存击穿与热点识别（P1）

**Goal**: 普通帖缓存缺失走实例内单飞 + 跨实例互斥锁 + 双重检查，全局仅一次回源；热点帖识别进入本地缓存，逻辑过期立即返回旧值 + 后台单飞刷新；定时预热与冷启动预热就绪。

**Independent Test**: 缓存过期瞬间 500 并发仅 1 次 DB 回源；制造热度后帖子进入本地缓存；删除 Redis 详情键短时仍本地命中；逻辑过期后并发请求立即返回且后台仅 1 次刷新；热点跌出后回落普通链路。

- [ ] T020 [US3] 在 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 实现重建防护：实例内 `ConcurrentHashMap<Long, CompletableFuture<PostBaseCache>>` 单飞合并（完成后移除，异常也移除避免脏 Future）；跨实例 `SET post:rebuild:lock:{id} instanceId:uuid NX PX rebuild-lock-ttl-ms`；获锁后双重检查 Redis 再查 DB，结束时用 `post_rebuild_unlock.lua` 释放；未获锁等待 `rebuild-wait-ms` 重读 Redis，仍无则受控回源；记录 `hit=DB` 日志
- [ ] T021 [US3] 在 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 实现本地热点缓存：有界 LRU/过期结构（容量 `hot-local-max-size`、物理 TTL `hot-local-physical-ttl-seconds`、逻辑过期 `hot-logical-ttl-seconds`）；读命中未过期返回（`hit=LOCAL`）；逻辑过期立即返回旧值并触发异步单飞刷新（`ConcurrentHashMap.newKeySet()` 去重，成功后更新 Redis + 本地并推进逻辑过期时间，失败移除标记并 warn）；提供 `putLocalHot`、`removeLocalHot`、`getHotIds` 等供预热与广播消费使用
- [ ] T022 [US3] 在 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 实现热度本机聚合：`ConcurrentHashMap<Long, LongAdder>` 记录读访问（`recordHotRead` +1）与点赞/评论互动（`recordHotInteraction` +5/+3）；提供 `drainHotCounts()` 返回并清零当批次计数供定时任务批量 `ZINCRBY post:hot:rank`；在 `LikeCounterServiceImpl.toggleLike`（`liked=true`）与 `PostServiceImpl.commentApost/replyComment` 成功处调用 `recordHotInteraction`
- [ ] T023 [US3] 新建 `backend/src/main/java/com/housedesign/job/PostHotRefreshJob.java`：`@Scheduled(fixedDelayString="${app.post-cache.hot-refresh-interval-ms:30000}", initialDelayString="${app.post-cache.hot-refresh-initial-delay-ms:10000}")`；流程 = 上报本机热度 → 衰减 `post:hot:rank`（按 `rank-decay-factor`，保留 score ≥ 1）→ 裁剪 Top `rank-max-size` → 取 Top N 回源 DB 刷新 Redis 缓存（带抖动 TTL）与本地热点条目（已删帖移除并记录）→ 跌出 Top N 移除本地条目；日志输出周期统计（localHit/redisHit/nullHit/bloomHit/dbLoad/degradeDb/overload/refreshSuccess/refreshFail/hitRate）
- [ ] T024 [P] [US3] 新建单元测试 `backend/src/test/java/com/housedesign/Service/impl/PostCacheLocalAndSingleFlightTest.java`（或拆两个测试类）：覆盖本地缓存容量淘汰、物理过期清理、逻辑过期只触发一次异步刷新、实例内单飞并发合并、锁 value 不匹配时不释放；以及 TTL 抖动落在 `[base, base+jitter]` 区间

**Checkpoint**: 穿透与击穿防护闭环，500 并发回源唯一可验证

---

## Phase 6: User Story 4 - 防缓存雪崩与故障降级（P2）

**Goal**: TTL 抖动、热点预热防集中过期；Redis 故障/熔断时热点走本地、非热点受全局回源并发上限保护、超限快速 503；Redis 恢复自动半开恢复；冷启动预热。

**Independent Test**: 批量 key TTL 分散；停 Redis 后热点仍可读、非热点高并发出现 503 而非 500/打垮 DB；恢复后熔断自动关闭；重启后预热生效。

- [ ] T025 [US4] 在 `backend/src/main/java/com/housedesign/Service/impl/PostCacheServiceImpl.java` 集成 `PostCacheCircuitBreaker` 与降级链路：所有 Redis 访问包裹为 `try { if (breaker.allowRequest()) ... recordSuccess() } catch (DataAccessException e) { breaker.recordFailure(); 走降级 }`；降级时先查本地热点（命中记 `hit=DEGRADE_LOCAL`），否则用 `Semaphore(db-fallback-max-concurrency)` `tryAcquire()` 回源 DB（记 `hit=DEGRADE_DB`），获取失败立即抛 `BusinessException(503, "系统繁忙，请稍后再试")` 并记 `degrade=OVERLOAD`；finally 释放信号量；布隆异常 fail-open 不阻塞
- [ ] T026 [US4] 确认 `PostCacheServiceImpl` 的详情/空值 TTL 均叠加随机抖动（`detail-ttl-seconds + rand(0, ttl-jitter-seconds)`、`null-ttl-seconds + rand(0, null-jitter-seconds)`）；确认 `PostHotRefreshJob` 预热周期（默认 30s）小于逻辑过期（600s）与基础 TTL（1800s），启动后首次预热在 `hot-refresh-initial-delay-ms` 执行；必要时在配置校验处输出告警
- [ ] T027 [P] [US4] 新建单元测试 `backend/src/test/java/com/housedesign/common/PostCacheCircuitBreakerTest.java`：覆盖连续失败达阈值打开、打开窗口内拒绝请求、窗口后半开探测、探测成功关闭、探测失败重新打开、成功后失败计数清零
- [ ] T028 [US4] 核对 `application-prod.yml` / `deploy/docker-compose.yml`（如需透传 `POST_CACHE_*` 环境变量）与 `docs/部署文档.md` 一致：确认默认值、环境变量名、RocketMQ 广播主题无需新增服务；若 Compose 已通过 `env_file` 注入则无需改动，否则仅补充变量透传

**Checkpoint**: 雪崩与故障降级闭环可验证

---

## Phase 7: User Story 5 - 可观测与最终验证（P2）

**Goal**: 日志可区分全部命中层级与降级/熔断事件，周期统计命中率；按 quickstart 完成全链路冒烟并同步文档。

**Independent Test**: 依次触发 LOCAL/REDIS/NULL/BLOOM/DB/DEGRADE_LOCAL/DEGRADE_DB/OVERLOAD/熔断 OPEN/CLOSED，日志均能检索到；周期统计输出合理命中率。

- [ ] T029 [US5] 在 `PostCacheServiceImpl` / `PostHotRefreshJob` 补齐统一统计与日志：`AtomicLong` 计数器记录各命中层级、拦截、回源、降级、过载、刷新成功/失败；周期统计日志按 `contracts/post-cache-api.md` §5 格式输出 `postCacheStats ... hitRate=...`；核对所有日志不含敏感信息与完整堆栈
- [ ] T030 [US5] 执行 `mvn clean test`（`cwd=backend`，按 AGENTS 若报 `NoClassDefFoundError` 先 `mvn clean compile`），确保新增单元测试与既有测试全部通过；记录验证结果
- [ ] T031 [US5] 按 [quickstart.md](./quickstart.md) 逐项冒烟：缓存命中与字段一致、评论数失效、删帖 404 与广播、非法/不存在 ID 穿透拦截、500 并发回源唯一、热点本地命中与逻辑过期刷新、TTL 抖动、Redis 停机降级与 503、熔断恢复、冷启动预热；记录实际结果
- [ ] T032 [US5] 文档回写与收尾：把实现结果、默认阈值、验证结论同步 `docs/需求文档.md`（C-14 状态与说明、N-11）、`docs/接口文档.md`、`docs/数据库设计.md`、`docs/部署文档.md`、`docs/TODO.md`；勾选本任务清单；确认无未提交调试残留与无关文件改动

---

## Dependencies & Execution Order

- Phase 1（T001–T004）与 Phase 2（T005–T010）为先决条件；T001–T004 与 T005–T010 内部可并行（[P]）。
- US1（T011–T016）依赖 Phase 2；US2（T017–T019）、US3（T020–T024）依赖 US1 的 `PostCacheServiceImpl` 骨架；US4（T025–T028）依赖 US3 本地缓存与热度任务；US5（T029–T032）依赖全部实现。
- 新增代码必须带类/方法/字段注释，沿用现有命名与分层；日志只记 `postId`/命中层级/原因。
