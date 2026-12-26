# Implementation Plan: 热点帖子缓存与缓存三防（穿透 / 击穿 / 雪崩）

**Branch**: `004-post-cache-hotspot` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/004-post-cache-hotspot/spec.md`

## Summary

把当前 `GET /api/posts/{id}`「每次直查 `t_post` + 单查 `t_user`」的读链路升级为**面向热点帖子的多级缓存体系**，在不改变接口契约与前端的前提下补齐缓存三防：

1. **缓存加速 + 写后一致**：帖子基础展示数据走「本地热点缓存（JVM）→ Redis `post:detail:{postId}` → MySQL」三级读取；缓存值只含准静态基础字段与 `commentCount`，`likeCount` 沿用 `LikeCounterService` 实时计数、`likedByMe` 按当前用户实时判定。发帖加入布隆过滤器；删帖、发评论、回复、删评论在**事务提交后**删除缓存并广播失效事件通知全部实例清理本地热点条目。
2. **防穿透**：非法 ID（`<=0`）直接 404；Redis Bitmap 布隆过滤器 `post:bloom`（启动分批重建、发帖写入、删除不移除）拦截一定不存在的 ID；数据库确认不存在写短时空值缓存 `post:null:{postId}`（TTL 60s + 抖动）；删除写失效同步清理详情与空值键，兜底布隆残留位。
3. **防击穿**：读请求本机聚合热度，周期上报 `post:hot:rank`（ZSet），定时任务取 Top N 识别热点并预热；热点帖进入本地缓存（有界容量 + 逻辑过期），逻辑过期后**立即返回旧值 + 后台单飞异步刷新**；普通帖子缺失走「实例内单飞（`ConcurrentHashMap` 合并）+ 跨实例互斥锁 `post:rebuild:lock:{postId}`（SET NX PX + 持有者校验释放）+ 双重检查」，保证全局仅一次回源。
4. **防雪崩与降级**：基础 TTL 1800s 叠加 0–300s 随机抖动；热点预热周期（30s）远小于 TTL，热点键不在请求路径上集中过期；Redis 连续失败触发简单熔断（失败阈值 + 打开窗口 + 半开探测），期间热点走本地、非热点回源数据库受全局信号量并发上限保护，超限快速返回 503 业务错误；启动后预热一次避免冷启动雪崩。
5. **可观测与配置化**：命中层级（LOCAL/REDIS/NULL/BLOOM/DB/DEGRADE）结构化日志、周期命中率统计日志；所有阈值绑定 `app.post-cache.*` 并支持环境变量覆盖。

## Technical Context

**Language/Version**: JDK 17（Spring Boot 3.2.5）

**Primary Dependencies**: 既有 Spring Web / Spring Data Redis（`StringRedisTemplate`）/ MyBatis-Plus / RocketMQ Spring Boot Starter / Hutool / Jackson；**不新增依赖**（本地缓存用 JDK 并发容器或 Hutool 既有缓存工具，布隆过滤器用 Redis Bitmap 自研，熔断用 JDK 原子计数实现）。

**Storage**:
- MySQL 8：**无表结构变更**（复用 `t_post`、`t_user`）。
- Redis 7：新增 String / Bitmap / ZSet 键：`post:detail:{postId}`、`post:null:{postId}`、`post:rebuild:lock:{postId}`、`post:bloom`、`post:hot:rank`。
- RocketMQ：新增广播主题 `post-cache-evict-topic` 与消费组 `post-cache-evict-consumer`（`MessageModel.BROADCASTING`），用于多实例本地热点缓存失效。
- COS 不涉及。

**Testing**: 后端 `mvn clean test`（新增布隆哈希/写入判定、TTL 抖动、单飞合并、熔断状态机等纯逻辑单元测试）；不涉及前端（`npm run build` 仅在确认前端未改时可不运行）；端到端与故障场景按 [quickstart.md](./quickstart.md) 人工冒烟（含不存在的 ID 压测、并发击穿、Redis 停机降级）。

**Target Platform**: Web，Docker Compose 部署（复用既有 MySQL/Redis/RocketMQ，无新增服务）。

**Project Type**: Web application（仅后端改动：`backend/`）

**Performance Goals**: 热点帖详情（本地命中）P95 < 50ms；普通帖缓存命中 P95 < 80ms；缓存缺失并发 500 时数据库回源 1 次；随机不存在 ID 压测数据库查询下降 ≥ 95%；Redis 故障时热点仍可服务、非热点回源并发不超上限。

**Constraints**: 不改变 `GET /api/posts/{id}` 响应结构、文案与鉴权；业务错误保持 HTTP 200 + `body.code` 非 200（鉴权 401 除外）；不新增依赖、不改表结构、不改前端；不在事务内写缓存；日志不含敏感信息；新增配置走环境变量。

**Scale/Scope**: 单帖热点并发按 500–1000 验证；热点 Top N 默认 100、本地容量默认 500；预计新增后端约 8–10 个类 + 修改 3–4 个文件，文档 5 处。

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则 | 门禁要求 | 本方案落实 | 结论 |
| --- | --- | --- | --- |
| I. 文档先行，契约单一事实源 | 先改 `docs/` 再写代码；接口三段式与 DTO 逐字一致 | Phase 1 先在 `docs/需求文档.md` 登记 C-14 与 N-11、`docs/接口文档.md` §5.3 补充缓存与 503 说明、`docs/数据库设计.md`「Redis 键设计」新增 5 个键与广播事件、`docs/部署文档.md` 新增 `POST_CACHE_*` 环境变量、`docs/TODO.md` 登记任务；接口字段不变 | PASS |
| II. 分层与职责单一 | Controller 只收参/调 Service/包 Result；DTO 不复用实体；禁止跨层 | Controller 不改；缓存读写/布隆/本地热点/熔断封装在 `Service/PostCacheService` + `impl`；消息消费独立 `consumer/`；定时任务独立 `job/`；缓存 DTO 放 `dto/cache`，失效消息放 `dto/message`；`PostServiceImpl` 只编排调用 | PASS |
| III. 安全与隐私默认从严 | 归属取 `UserContext`；不存在与越权统一 404；禁止 null 表达失败；日志脱敏 | 详情读只按帖子 ID 缓存公共展示字段，`likedByMe` 不入缓存；不存在统一 404；过载抛 `BusinessException(503, ...)`；日志仅 postId/命中层级/原因 | PASS |
| IV. 可验证的交付门禁 | `mvn clean test`；真实样例 | 末尾任务执行单元测试与 `mvn clean test`；按 quickstart 完成穿透/击穿/雪崩/一致性冒烟；接口文档补充 503 失败样例 | PASS |
| V. 克制演进 | 不擅自新增依赖/大重构/改无关文件 | 不改前端、不改表结构、不新增依赖；新增消息主题复用既有 RocketMQ；缓存范围仅帖子详情读链路，列表/关注流/评论列表不动 | PASS |

**Post-Phase-1 复核**：设计未引入越权路径与硬编码密钥；仅新增 Redis 键与 1 个广播主题，均登记进文档任务；五条原则全部 PASS，无需 Complexity Tracking。

## 关键取舍

| 取舍点 | 选择 | 为什么 | 被否方案 |
| --- | --- | --- | --- |
| 缓存粒度与内容 | 只缓存帖子基础数据（含 `commentCount`），`likeCount`/`likedByMe` 不缓存 | 基础数据准静态（无帖子编辑 C-10），缓存收益最大；点赞与「我是否赞过」已有实时链路，避免按用户维度缓存爆炸 | 缓存完整 `PostResponse`：`likedByMe` 与用户绑定无法共享；点赞数会滞后于 `like:count` |
| 本地缓存实现 | JDK 并发容器 + 有界 LRU/过期（或 Hutool 既有缓存工具），仅存热点 Top N | 不新增依赖，热点数量可控（默认 100，容量 500），无 OOM 风险 | 引入 Caffeine：违反「不擅自新增依赖」；全量本地缓存：内存随帖子数增长不可控 |
| 热点识别方式 | 读请求本机 `LongAdder` 聚合，定时批量 `ZINCRBY` 上报 `post:hot:rank`；互动加权；周期裁剪 Top 500 | 每次读直接 ZINCRBY 会让缓存读多一次 Redis 写；本机聚合把写放大降到 10 秒一次一批 | 每次读直接写 ZSet：热点越热 Redis 写压力越大；只按点赞数定热点：沉默浏览型热点被漏判 |
| 击穿保护（热点） | 本地缓存逻辑过期：过期后立即返回旧值 + 后台单飞刷新；定时预热主动续期 | 热点读永不阻塞；预热周期 < 逻辑过期，基本不走到过期路径 | 热点也走互斥锁等待回源：过期瞬间请求被阻塞，P95 抖动；热点永不过期：数据永不更新 |
| 击穿保护（普通） | 实例内单飞 + 跨实例 `SET NX PX` 互斥锁 + 双重检查 + 短等待重读 | 单飞消除同实例重复回源，分布式锁覆盖多实例；短等待后仍无则受控回源，避免死等 | 只加分布式锁不合并同实例：同实例大量线程空转等锁；只靠本地锁：多实例仍会重复回源 |
| 穿透防护 | 非法 ID 校验 + Redis Bitmap 布隆过滤器 + 空值缓存三层 | 布隆拦截绝大多数随机 ID；空值缓存兜住假阳性与已删帖残留位；布隆自研基于已有 Redis，不引依赖 | 仅空值缓存：每个新随机 ID 仍会打一次 DB；仅布隆：假阳性与已删帖仍需 DB 校验 |
| 布隆过滤器删除 | 删除不摘位，只用空值缓存与写失效兜底 | 标准布隆不支持删除，计数布隆/布谷鸟复杂度高、收益低；假阳性率约 0.5% 可接受 | 计数布隆：位图膨胀、实现复杂；删帖时重建全量位图：热点写路径代价高 |
| 缓存一致性 | 事务提交后失效（删详情键 + 广播本地失效 + 清空值）；评论数变化用失效而非更新 | 事务内不写缓存避免脏数据回填；失效比更新简单且无并发覆盖；下一次读由互斥重建回填最新值 | 事务内同步更新缓存：回滚时缓存污染、并发写覆盖；延迟双删：本期失效+广播已足够，避免过度设计 |
| 多实例本地失效 | RocketMQ 广播消息 + 预热周期（30s）与本地物理过期兜底 | 复用既有 RocketMQ，不引 Pub/Sub 新组件；消息丢失时预热会刷新/剔除已删帖，保证秒级最终一致 | Redis Pub/Sub：需额外配置监听容器且断线丢消息；不广播只等 TTL：已删帖展示时间过长 |
| 雪崩尾保护 | Redis 简单熔断（连续失败阈值 + 打开窗口 + 半开）+ DB 回源全局信号量限流，超限 503 | 不新增 Resilience4j 等依赖；核心是保护数据库不被故障转移流量打垮 | 直接全量回源 DB：Redis 故障瞬间打挂数据库；直接拒绝所有请求：热点本可本地服务却被拒 |
| 修改用户资料对缓存的影响 | 不联动失效，接受缓存 TTL 内昵称/头像延迟 | 改用户资料需反查其全部帖子缓存键，成本高收益低；TTL 30 分钟可接受 | 资料变更时批量删缓存：需新增按作者索引维护缓存键，范围膨胀 |
| 降级失败提示 | 过载返回业务错误 503「系统繁忙，请稍后再试」 | 沿用项目业务错误约定（HTTP 200 + body.code 503），前端错误提示机制无需改动 | 返回 200 空数据：误导前端为帖子不存在；返回 HTTP 503：破坏统一响应约定 |

## Project Structure

### Documentation (this feature)

```text
specs/004-post-cache-hotspot/
├── spec.md              # 需求规格（已产出）
├── plan.md              # 本文件
├── research.md          # Phase 0 技术决策记录
├── data-model.md        # Phase 1 缓存模型（Redis 键、本地条目、消息、配置项）
├── contracts/
│   └── post-cache-api.md# Phase 1 对外契约与内部缓存/消息契约
├── quickstart.md        # 端到端验证与穿透/击穿/雪崩冒烟步骤
├── tasks.md             # 任务拆解（/speckit-tasks 产出）
└── checklists/
    └── requirements.md  # 需求质量清单
```

### Source Code (repository root)

```text
backend/src/main/java/com/housedesign/
├── config/
│   └── PostCacheProperties.java          # app.post-cache.* 配置绑定
├── common/
│   ├── PostCacheConstants.java           # 键前缀、广播主题/消费组、命中层级常量
│   ├── PostBloomFilter.java              # Redis Bitmap 布隆过滤器（写入/判定/分批重建）
│   └── PostCacheCircuitBreaker.java      # Redis 访问简单熔断（失败计数/打开窗口/半开探测）
├── Service/
│   ├── PostCacheService.java             # 详情缓存读写、热点本地缓存、失效、热度统计接口
│   └── impl/PostCacheServiceImpl.java    # 多级读链路、单飞+互斥重建、空值、TTL 抖动、降级限流
├── job/
│   └── PostHotRefreshJob.java            # @Scheduled 热度上报/排行榜衰减/热点预热/命中统计日志
├── consumer/
│   └── PostCacheEvictConsumer.java       # 广播消费 post-cache-evict-topic，清理本地热点缓存
├── dto/
│   ├── cache/PostBaseCache.java          # 缓存值 DTO（帖子基础展示数据）
│   └── message/PostCacheEvictMessage.java# 失效广播消息（postId、reason）
├── Service/impl/PostServiceImpl.java     # getPostDetail 接入缓存；发帖加布隆；删帖/评论写路径提交后失效
└── (PostMapper / PostService 接口如需新增按 ID 批量查询热点帖方法)

backend/src/main/resources/
├── application.yml / application-prod.yml # app.post-cache.* 配置（env 可覆盖）

docs/
├── 需求文档.md / 接口文档.md / 数据库设计.md / 部署文档.md / TODO.md
```

**Structure Decision**: 沿用既有 `Controller → Service + impl → Mapper` 分层与 `consumer/`、`job/` 横切包约定；缓存逻辑全部收口在 `PostCacheService`，`PostServiceImpl` 只在读路径委托、在写路径提交后触发失效，不把缓存细节散落进业务方法；Controller 与 DTO 响应零改动。

## 核心读链路（实现蓝图）

```text
GET /api/posts/{id}
  → PostController.getPostDetail(id)（不改）
  → PostServiceImpl.getPostDetail(id)
      1) id <= 0 → 404（不查缓存/DB）
      2) PostCacheService.getBasePost(id)
           a) 本地热点缓存命中：
                未逻辑过期 → 返回（LOCAL）
                已逻辑过期 → 立即返回旧值 + 后台异步刷新（单飞，成功后更新 Redis+本地）
           b) 布隆过滤器判定「一定不存在」→ 返回 null（BLOOM）
           c) Redis GET post:detail:{id} 命中 → 回填本地(若在热点集合) → 返回（REDIS）
           d) Redis GET post:null:{id} 命中 → 返回 null（NULL）
           e) 未命中：
                实例内单飞合并（同一 id 同 Future）
                跨实例 Redis 锁 SET NX PX 5000 value=instanceId:uuid
                  获锁 → 双重检查 → 查 DB
                    存在 → SET post:detail:{id} JSON，TTL=1800+rand(0,300)s（DB）
                    不存在 → SET post:null:{id} "1"，TTL=60+rand(0,10)s
                    放锁（Lua 比对 value 才 DEL）
                  未获锁 → 等待 ≤100ms 重读 Redis；仍无则受控回源 DB（信号量）
      3) base 为 null → 404「抱歉，帖子不存在了~」
      4) likeCount/likedByMe 仍由 LikeCounterService 实时获取
      5) 装配 PostResponse 返回（字段与改造前一致）
  Redis 异常：熔断判定；熔断打开 → 本地热点命中可直接返回；否则跳过 Redis 受控回源 DB
               （全局信号量上限 50，超限抛 BusinessException(503, "系统繁忙，请稍后再试")）
```

## 写路径一致性

| 写操作 | 时机 | 动作 |
| --- | --- | --- |
| 发帖 `postApost` | 插入成功后 | `bloom.add(postId)`（失败仅告警，不影响发帖） |
| 删帖 `deletePost` | 事务提交后 | `DEL post:detail:{id}`、`DEL post:null:{id}`、移除本机本地条目、发送 `post-cache-evict-topic` 广播 |
| 发评论 `commentApost` | 事务提交后（`comment_count + 1` 之后） | 同上（失效帖子详情缓存，下次读取回填最新 `commentCount`） |
| 回复评论 `replyComment` | 事务提交后（`comment_count + 1` 之后） | 同上 |
| 删评论 `delComment` | 事务提交后（`comment_count - n` 之后） | 同上 |
| 点赞/取消点赞 | — | 不处理：`likeCount`/`likedByMe` 不在详情缓存内 |

> 提交后动作统一用 `TransactionSynchronizationManager.registerSynchronization(afterCommit)` 或 `TransactionTemplate` 包装的提交后回调；无事务时立即执行。广播发送失败仅记录 warn，由预热周期（30s）与本地物理过期兜底。

## 数据模型摘要（详见 data-model.md）

| 对象 | 说明 |
| --- | --- |
| `post:detail:{postId}` | String(JSON `PostBaseCache`)，TTL `1800 + rand(0,300)s` |
| `post:null:{postId}` | String `"1"`，TTL `60 + rand(0,10)s` |
| `post:rebuild:lock:{postId}` | String `instanceId:uuid`，`SET NX PX 5000` |
| `post:bloom` | Bitmap，`bloom-bits=2^24`，`bloom-hash-count=3` |
| `post:hot:rank` | ZSet，member=postId，score=窗口热度（定时衰减、裁剪 Top 500） |
| 本地热点缓存 | JVM 有界结构：`Map<Long, HotEntry{PostBaseCache data, logicalExpireAt}>`，容量 500，逻辑过期 600s，物理清扫 300s |
| `post-cache-evict-topic` | RocketMQ 广播主题；消息体 `{postId, reason, ts}` |

## 配置项摘要（绑定 `app.post-cache.*`）

| 配置 | 默认值 | 环境变量 |
| --- | --- | --- |
| `detail-ttl-seconds` | 1800 | `POST_CACHE_DETAIL_TTL_SECONDS` |
| `ttl-jitter-seconds` | 300 | `POST_CACHE_TTL_JITTER_SECONDS` |
| `null-ttl-seconds` | 60 | `POST_CACHE_NULL_TTL_SECONDS` |
| `null-jitter-seconds` | 10 | `POST_CACHE_NULL_JITTER_SECONDS` |
| `hot-top-n` | 100 | `POST_CACHE_HOT_TOP_N` |
| `hot-local-max-size` | 500 | `POST_CACHE_HOT_LOCAL_MAX_SIZE` |
| `hot-local-physical-ttl-seconds` | 300 | `POST_CACHE_HOT_LOCAL_PHYSICAL_TTL_SECONDS` |
| `hot-logical-ttl-seconds` | 600 | `POST_CACHE_HOT_LOGICAL_TTL_SECONDS` |
| `hot-refresh-interval-ms` | 30000 | `POST_CACHE_HOT_REFRESH_INTERVAL_MS` |
| `hot-refresh-initial-delay-ms` | 10000 | `POST_CACHE_HOT_REFRESH_INITIAL_DELAY_MS` |
| `rank-flush-interval-ms` | 10000 | `POST_CACHE_RANK_FLUSH_INTERVAL_MS` |
| `rank-max-size` | 500 | `POST_CACHE_RANK_MAX_SIZE` |
| `rank-decay-factor` | 0.9 | `POST_CACHE_RANK_DECAY_FACTOR` |
| `rebuild-lock-ttl-ms` | 5000 | `POST_CACHE_REBUILD_LOCK_TTL_MS` |
| `rebuild-wait-ms` | 100 | `POST_CACHE_REBUILD_WAIT_MS` |
| `bloom-bits` | 16777216 | `POST_CACHE_BLOOM_BITS` |
| `bloom-hash-count` | 3 | `POST_CACHE_BLOOM_HASH_COUNT` |
| `db-fallback-max-concurrency` | 50 | `POST_CACHE_DB_FALLBACK_MAX_CONCURRENCY` |
| `redis-circuit-failure-threshold` | 5 | `POST_CACHE_REDIS_CIRCUIT_FAILURE_THRESHOLD` |
| `redis-circuit-open-seconds` | 30 | `POST_CACHE_REDIS_CIRCUIT_OPEN_SECONDS` |

## Complexity Tracking

无违例。
