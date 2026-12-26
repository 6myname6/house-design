# Data Model: 热点帖子缓存与缓存三防

**Feature**: `004-post-cache-hotspot` | **Date**: 2026-12-23 | **Plan**: [plan.md](./plan.md)

> 本特性**不新增或修改 MySQL 表结构**，数据模型由 Redis 键、JVM 本地缓存结构、RocketMQ 广播消息与配置项组成。
> 所有 Redis 键前缀、主题与消费组名称以 `PostCacheConstants` 为唯一代码常量源，并同步写入 `docs/数据库设计.md`「Redis 键设计」。

## 1. Redis 键设计

| 键 | 类型 | 值 / 成员 | TTL | 写入方 | 读取方 | 说明 |
| --- | --- | --- | --- | --- | --- | --- |
| `post:detail:{postId}` | String（JSON） | `PostBaseCache` JSON | `detail-ttl-seconds + rand(0, ttl-jitter-seconds)`，默认 1800s + 0–300s | `PostCacheServiceImpl` 回源回填、热点预热 | 详情读链路、热点预热 | 帖子基础展示数据；不包含 `likedByMe` 与实时 `likeCount` |
| `post:null:{postId}` | String | 固定 `"1"` | `null-ttl-seconds + rand(0, null-jitter-seconds)`，默认 60s + 0–10s | 回源确认帖子不存在时 | 详情读链路 | 防穿透空值占位；删帖写失效时一并删除 |
| `post:rebuild:lock:{postId}` | String | `{instanceId}:{uuid}` | `SET NX PX rebuild-lock-ttl-ms`（默认 5000ms） | 回源前抢锁 | 回源请求 | 跨实例互斥重建；Lua 比对 value 后才 DEL，防误删 |
| `post:bloom` | Bitmap | 存在帖子 ID 的位图 | 无（可重建） | 启动重建、发帖成功、删帖不摘位 | 详情读链路 | 默认 `bloom-bits=16777216`（2MB）、`bloom-hash-count=3`；允许假阳性，不允许假阴性 |
| `post:hot:rank` | ZSet | member=`postId`，score=窗口热度 | 无（周期衰减、裁剪） | `PostHotRefreshJob` 周期上报热度、互动加权 | `PostHotRefreshJob` | 取 Top N 识别热点；裁剪保留 Top `rank-max-size`（默认 500） |

### 1.1 键命名的边界约定

- 所有键只由服务端使用 `Long postId` 拼接，不接受客户端传入的键名片段。
- 空值键与详情键**分开**：便于详情回填时不覆盖空值标记语义，也便于删帖时显式清理两者。
- 互斥锁 value 必须包含实例标识与随机 UUID，释放脚本：

```lua
-- 仅当锁值仍属于当前持有者才删除，避免锁过期被他人获取后误删
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
else
    return 0
end
```

## 2. 缓存值结构（`PostBaseCache`）

位于 `backend/src/main/java/com/housedesign/dto/cache/PostBaseCache.java`，字段与 `PostResponse` 的基础字段一一对应（`comments` 不缓存，响应装配时固定 `List.of()`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Long | 帖子 ID |
| `userId` | Long | 作者用户 ID |
| `authorName` | String | 作者昵称（回源时由 `t_user` 补查） |
| `authorAvatar` | String | 作者头像 URL |
| `content` | String | 帖子正文 |
| `images` | List\<String\> | 图片 URL 列表 |
| `createdAt` | LocalDateTime | 发布时间（Jackson 序列化保持 ISO 格式，与接口响应一致） |
| `commentCount` | Integer | 评论数（写路径评论变化后失效缓存，读时以数据库为准） |

**不入缓存的字段**：

- `likeCount`：由 `LikeCounterService` 实时读取（C-13，`like:count:{postId}` / 回源 `t_post.like_count`）。
- `likedByMe`：按当前登录用户实时判断，避免跨用户串状态。
- `comments`：响应固定空数组，评论由独立接口 `GET /api/posts/{postId}/comments` 提供。

**序列化约定**：使用与 Spring MVC 一致的 Jackson `ObjectMapper`（Spring 注入），时间字段格式与接口响应保持一致，避免缓存命中与回源返回的 JSON 时间格式不同。

## 3. 本地热点缓存结构

位于 `PostCacheServiceImpl` 内部（或独立内部类），仅存**当前 Top N 热点帖子**：

```text
HotPostLocalCache
  maxSize              = hot-local-max-size（默认 500）
  physicalTtlSeconds   = hot-local-physical-ttl-seconds（默认 300，兜底清理）
  logicalTtlSeconds    = hot-logical-ttl-seconds（默认 600，逻辑过期判断）
  entries: 有界 Map<Long, HotEntry>
    HotEntry {
      PostBaseCache data          // 最近一次成功回填/刷新的基础数据
      long logicalExpireAtMillis  // data 的逻辑过期时间戳
      long physicalExpireAtMillis // 物理清理时间戳（兜底）
    }
```

| 行为 | 规则 |
| --- | --- |
| 读命中且未逻辑过期 | 直接返回 `data`，命中层级 `LOCAL` |
| 读命中且已逻辑过期 | 立即返回旧 `data`；`tryMarkRefreshing(postId)` 成功（`ConcurrentHashMap.newKeySet()` 去重）后提交异步刷新；刷新成功后更新 Redis 与本地条目并推进 `logicalExpireAtMillis` |
| 异步刷新失败 | 记录 warn，保留旧值并移除刷新标记（下一读请求可再次触发），等待下次预热或回源刷新 |
| 热点写入/晋升 | `PostHotRefreshJob` 将 Top N 帖子回填进本地条目 |
| 热点跌落 | 预热任务将不在 Top N 的条目从本地缓存移除 |
| 写失效 | 广播消费端按 postId 移除本地条目 |
| 物理清理 | 定时任务或写入时惰性清理超过 `physicalExpireAtMillis` 的条目，控制内存 |
| 有界淘汰 | 容量达到上限时按最近最少使用/最旧过期淘汰（JDK `LinkedHashMap(accessOrder=true)` 加锁封装或 Hutool `LRUCache`） |

**边界**：本地条目是实例级数据，多实例由广播失效 + 30s 预热周期保证秒级最终一致；缓存值仍在有效期内且未被广播触达时，可能短暂展示旧 `commentCount` 或已删帖子，兜底上限为预热周期（30s）与物理 TTL（300s）。

## 4. 布隆过滤器设计

| 项 | 值 |
| --- | --- |
| 位图键 | `post:bloom`（Redis Bitmap，`SETBIT`/`GETBIT`） |
| 位长 `m` | `bloom-bits`，默认 `16777216`（2^24 位 ≈ 2MB） |
| 哈希数 `k` | `bloom-hash-count`，默认 3 |
| 哈希函数 | Hutool `HashUtil.murmur64` 对 `salt1..saltK + postId` 取值，再对 `m` 取模 |
| 估算误判率 | n=100 万时约 0.45%（远低于 1% 验收上限） |
| 写入时机 | 发帖插入成功后 `add(postId)`；应用启动后分批扫描 `SELECT id FROM t_post` 重建（幂等） |
| 拦截时机 | 详情读链路中，本地热点缓存未命中之后、Redis 详情缓存之前；Redis 不可用或熔断打开时跳过 |
| 删除处理 | 不摘位；删帖后残留位只造成假阳性，由「详情缓存已失效 → DB 查不到 → 写空值缓存」兜底 |
| 失败策略 | 布隆读写异常一律视为「不拦截」（fail-open），继续走缓存/DB 链路并记 warn，不能因防穿透组件故障导致正常读不可用 |

## 5. RocketMQ 广播消息（`post-cache-evict-topic`）

| 项 | 值 |
| --- | --- |
| Topic | `post-cache-evict-topic` |
| 消费组 | `post-cache-evict-consumer` |
| 消费模式 | `MessageModel.BROADCASTING`（每个实例都收到） |
| 消息体 | `PostCacheEvictMessage { Long postId; String reason; Long timestamp; }`（字段与 `dto/message/PostCacheEvictMessage` 一致） |
| 发送时机 | 删帖、发评论、回复评论、删除评论在事务提交后；Redis 详情缓存已由发起实例删除 |
| 消费动作 | 移除本地热点缓存中的 `postId`；幂等（重复消费无副作用） |
| 发送失败 | 记 warn，不影响主写流程；由预热周期（30s，检测已删帖并刷新）与本地物理 TTL 兜底 |
| 消费失败 | 记 warn；广播模式下不追求消息重试补偿，依赖预热周期兜底 |

> 该主题为**内部失效通知**，不对外暴露；消息字段变更不涉及接口文档三段式，但需同步本文件与部署文档（RocketMQ 自动建 Topic/订阅组，无需新增服务）。

## 6. 配置项（`app.post-cache.*`）

绑定类：`backend/src/main/java/com/housedesign/config/PostCacheProperties.java`，`@ConfigurationProperties(prefix = "app.post-cache")`，所有字段带中文注释并从环境变量兜底。

| 配置项 | 默认值 | 环境变量 | 含义 |
| --- | --- | --- | --- |
| `detail-ttl-seconds` | 1800 | `POST_CACHE_DETAIL_TTL_SECONDS` | 帖子详情缓存基础 TTL（秒） |
| `ttl-jitter-seconds` | 300 | `POST_CACHE_TTL_JITTER_SECONDS` | 详情 TTL 随机抖动上限（秒，0..N） |
| `null-ttl-seconds` | 60 | `POST_CACHE_NULL_TTL_SECONDS` | 空值缓存基础 TTL（秒） |
| `null-jitter-seconds` | 10 | `POST_CACHE_NULL_JITTER_SECONDS` | 空值 TTL 随机抖动上限（秒） |
| `hot-top-n` | 100 | `POST_CACHE_HOT_TOP_N` | 热点判定 Top N |
| `hot-local-max-size` | 500 | `POST_CACHE_HOT_LOCAL_MAX_SIZE` | 本地热点缓存容量上限 |
| `hot-local-physical-ttl-seconds` | 300 | `POST_CACHE_HOT_LOCAL_PHYSICAL_TTL_SECONDS` | 本地条目物理保留上限（秒） |
| `hot-logical-ttl-seconds` | 600 | `POST_CACHE_HOT_LOGICAL_TTL_SECONDS` | 本地条目逻辑过期时间（秒） |
| `hot-refresh-interval-ms` | 30000 | `POST_CACHE_HOT_REFRESH_INTERVAL_MS` | 热度上报/热点预热周期（毫秒） |
| `hot-refresh-initial-delay-ms` | 10000 | `POST_CACHE_HOT_REFRESH_INITIAL_DELAY_MS` | 启动后首次预热延迟（毫秒） |
| `rank-flush-interval-ms` | 10000 | `POST_CACHE_RANK_FLUSH_INTERVAL_MS` | 本机热度计数批量上报周期（毫秒） |
| `rank-max-size` | 500 | `POST_CACHE_RANK_MAX_SIZE` | `post:hot:rank` 保留的最大成员数 |
| `rank-decay-factor` | 0.9 | `POST_CACHE_RANK_DECAY_FACTOR` | 热度周期性衰减系数（0–1） |
| `rebuild-lock-ttl-ms` | 5000 | `POST_CACHE_REBUILD_LOCK_TTL_MS` | 重建互斥锁 TTL（毫秒） |
| `rebuild-wait-ms` | 100 | `POST_CACHE_REBUILD_WAIT_MS` | 未抢到锁时的等待重读时间（毫秒） |
| `bloom-bits` | 16777216 | `POST_CACHE_BLOOM_BITS` | 布隆位图位数 |
| `bloom-hash-count` | 3 | `POST_CACHE_BLOOM_HASH_COUNT` | 布隆哈希次数 |
| `db-fallback-max-concurrency` | 50 | `POST_CACHE_DB_FALLBACK_MAX_CONCURRENCY` | Redis 不可用/熔断时回源数据库的最大并发数 |
| `redis-circuit-failure-threshold` | 5 | `POST_CACHE_REDIS_CIRCUIT_FAILURE_THRESHOLD` | Redis 连续失败触发熔断的阈值 |
| `redis-circuit-open-seconds` | 30 | `POST_CACHE_REDIS_CIRCUIT_OPEN_SECONDS` | 熔断打开窗口（秒） |

**校验边界**（实现时在 `PostCacheProperties` 或使用处保证）：`detail-ttl-seconds > 0`、`hot-refresh-interval-ms < hot-logical-ttl-seconds * 1000`、`rank-decay-factor ∈ (0, 1]`、`bloom-bits > 0`、`bloom-hash-count ≥ 1`、`hot-top-n ≤ rank-max-size`；非法值启动即失败或收敛到默认值并告警（实现任务中明确）。

## 7. 热度统计模型

| 来源 | 权重 | 上报方式 |
| --- | --- | --- |
| 帖子详情读取（本地命中/Redis 命中/回源成功） | +1 每次 | 本机 `ConcurrentHashMap<Long, LongAdder>` 累加，`PostHotRefreshJob` 按 `rank-flush-interval-ms`（10s）批量 `ZINCRBY` 上报后清零 |
| 帖子点赞成功（`liked=true`） | +5 | 服务层记录到同一本机聚合器，随批次上报 |
| 帖子评论/回复成功 | +3 | 同上 |

**排行榜维护**（`PostHotRefreshJob`）：

1. `ZINCRBY` 批量上报本机热度；
2. 按 `rank-decay-factor` 衰减旧热度（读取全部成员 score × 衰减系数，保留 score ≥ 1 的成员；或 Lua 批量处理）；
3. `ZREMRANGEBYRANK` 裁剪只保留 Top `rank-max-size`；
4. `ZREVRANGE post:hot:rank 0 hot-top-n-1 WITHSCORES` 取 Top N 作为当前热点集合；
5. 对 Top N 帖子回源数据库刷新 `PostBaseCache`（不存在的帖子：从排行榜与缓存移除、清本地条目），写入 Redis `post:detail:{id}`（带抖动 TTL）并更新本地热点条目（刷新 `logicalExpireAtMillis`、`physicalExpireAtMillis`）；
6. 将跌出 Top N 的帖子从本地缓存移除；
7. 输出周期命中/拦截/降级统计日志。

**冷启动**：应用启动后延迟 `hot-refresh-initial-delay-ms` 执行首次第 4–6 步，预热 Top N，避免启动后热点请求集中回源。

## 8. 缓存一致性矩阵

| 变化 | 详情缓存动作 | 本地缓存动作 | 最终一致边界 |
| --- | --- | --- | --- |
| 发帖 | 不预写（避免无谓占用），加入布隆 | — | 首次访问回填 |
| 删帖 | 事务提交后 DEL detail + DEL null | 本机 + 广播通知全部实例移除 | 广播即时；兜底 ≤ 30s（预热检测） |
| 发评论 / 回复 / 删评论 | 事务提交后 DEL detail + DEL null | 同上 | 下一次读回填最新 `commentCount` |
| 点赞 / 取消点赞 | 不处理（点赞数不在详情缓存） | — | 实时计数链路 |
| 修改昵称/头像 | 不处理 | — | 详情缓存 TTL 内可能展示旧昵称/头像（已登记取舍） |
| 热点预热 | 刷新 `post:detail:{id}`（覆盖旧值，带抖动 TTL） | 更新本地条目 | 30s 周期 |
| 热点跌出 | 保留 Redis 缓存直至自然过期（仍走普通链路） | 移除本地条目 | 下个刷新周期生效 |
