# Research: 热点帖子缓存与缓存三防

**Feature**: `004-post-cache-hotspot` | **Date**: 2026-12-23

## 现状盘点

| 项 | 现状 | 依据 |
| --- | --- | --- |
| 帖子详情读链路 | `PostServiceImpl.getPostDetail(id)` 直接 `postMapper.selectById` + `userMapper.selectById`，无缓存；不存在抛 `BusinessException(404, "抱歉，帖子不存在了~")` | `PostServiceImpl.java` L314–329 |
| 点赞数与状态 | 已由 C-13 `LikeCounterService` 优先读 Redis（`like:count:{postId}`、`like:user:{userId}`），缺失回源 DB | `PostServiceImpl.java` L323–327 |
| 评论数 | `t_post.comment_count`，评论/回复/删除评论用原子 SQL 增减，未通知任何缓存 | `PostServiceImpl.java` L477–480、L527–529、L572–574 |
| 发帖 | 插入 `t_post` 后返回；PUSH 模式同事务写 `t_feed_outbox` | `PostServiceImpl.java` L176–209 |
| 删帖 | 事务内级联删除评论点赞、评论、帖子点赞、帖子本体 | `PostServiceImpl.java` L358–394 |
| Redis 接入 | `StringRedisTemplate` + Lua 脚本已用于登录限流、验证码、AI 记忆、Feed 收件箱、点赞计数 | `LikeCounterServiceImpl.java`、`FeedServiceImpl` |
| RocketMQ | 已有 `rocketmq-spring-boot-starter:2.3.1`，已用于扇出、点赞关系、延迟回写 | `pom.xml` L122–127 |
| 本地缓存 / 布隆 / 熔断 | 无现成组件；项目未引入 Caffeine / Guava / Resilience4j；已有 Hutool 5.8.8 | `pom.xml` |
| 接口契约 | `GET /api/posts/{id}` 三段式已定稿，响应 `PostResponse`，`comments` 恒空数组 | `docs/接口文档.md` §5.3 |

## 决策记录

### D1 本地热点缓存实现：JDK 并发容器（或 Hutool 现有缓存），不新增 Caffeine

- **问题**：热点帖子需要实例内极速命中，是否需要引入 Caffeine？
- **结论**：不新增依赖。热点集合规模由 `hot-top-n`（默认 100）与 `hot-local-max-size`（500）控制，使用 `LinkedHashMap(accessOrder=true)` + 读写锁或 `ConcurrentHashMap` + 定时清理即可满足「有界容量 + 逻辑过期 + 物理兜底」。
- **理由**：符合宪法 V「不擅自新增依赖」；热点规模小，Caffeine 的高并发高级特性收益有限。
- **风险与缓解**：自研实现需加锁保证 LRU 结构线程安全；实现后由单元测试覆盖容量淘汰、逻辑过期与并发刷新标记。

### D2 布隆过滤器：Redis Bitmap + Hutool `HashUtil.murmur64`，自研

- **问题**：防穿透使用本地布隆还是 Redis 共享布隆？是否需要支持删除？
- **结论**：使用 Redis Bitmap 共享位图 `post:bloom`，默认 2^24 位、3 个哈希；启动时分批扫描 `t_post` 重建，发帖写入，删除不摘位。
- **理由**：多实例共享同一份位图，无需各自重建同步；Redis 已在链路中；Hutool 已提供 MurmurHash，无需引入 Guava。
- **风险与缓解**：Redis 故障时布隆不可用 → fail-open 不拦截并记 warn，避免防穿透组件拖垮正常读；假阳性与已删帖残留位 → 空值缓存 + DB 校验兜底。

### D3 热点识别：本机聚合后周期上报 ZSet，而非每次读直接 ZINCRBY

- **问题**：热点排行如何统计才能既准确又不给 Redis 增加读路径写放大？
- **结论**：每次详情读在本机 `ConcurrentHashMap<Long, LongAdder>` 计数，10s 批量 `ZINCRBY` 上报 `post:hot:rank`；点赞 +5、评论 +3 加权；周期按系数衰减并裁剪 Top 500。
- **理由**：热点读 QPS 越高，直接 ZINCRBY 的写放大越严重；本机聚合把写次数降为「周期 × 独立帖子数」。
- **风险与缓解**：多实例间计数有 10s 延迟 → 热点识别允许秒级延迟，预热周期 30s 已覆盖；实例重启丢失未上报计数 → 可接受（热度是近似值）。

### D4 击穿保护：热点逻辑过期 + 后台单飞刷新；普通帖互斥锁重建 + 实例内单飞

- **问题**：热点与普通帖子是否用同一套互斥锁等待回源？
- **结论**：不同。热点走本地缓存「逻辑过期返回旧值 + 异步刷新」，并靠 30s 预热主动续期；普通帖走「实例内单飞合并 + 跨实例 `SET NX PX` 互斥锁 + 双重检查 + 短等待重读」。
- **理由**：热点过期瞬间不能让用户等待回源，否则 P95 抖动明显；普通帖没有常驻本地条目，必须用锁把并发的 DB 查询压成一次。
- **风险与缓解**：逻辑过期后返回旧数据可能短暂滞后 → 写路径广播失效 + 预热每 30s 更新；单飞 Future 需要异常兜底，避免失败结果被后续请求复用 → 完成后移除 `inFlight` 记录。

### D5 写后失效：事务提交后删缓存 + MQ 广播清理本地，不采用延迟双删

- **问题**：如何保证删帖/评论数变化后缓存一致？是否需要延迟双删？
- **结论**：在事务提交后执行：DEL `post:detail:{id}`、DEL `post:null:{id}`、移除本机本地条目、发送 `post-cache-evict-topic` 广播。不引入延迟双删。
- **理由**：事务内不写缓存，提交后才删，已覆盖「读回源读到旧值再写缓存」的主要竞态；延迟双删需要额外延迟任务/消息，本期收益不足。极窄并发窗口（读在删前回填旧值）由下一次写失效或 TTL 兜底。
- **风险与缓解**：`TransactionSynchronizationManager` 需处理无事务场景；广播发送失败不影响主流程，由预热周期兜底。

### D6 雪崩保护：TTL 抖动 + 多级缓存 + 简单熔断 + DB 回源信号量

- **问题**：不引入 Resilience4j 如何实现雪崩保护？
- **结论**：TTL 基础值 + 随机 0–300s 抖动；热点本地缓存承担 Redis 故障时的读流量；自研轻量熔断器（连续失败计数 → 打开窗口 → 半开探测）；DB 回源使用 `Semaphore(db-fallback-max-concurrency)`，`tryAcquire` 失败立即抛 503 业务错误。
- **理由**：需求核心是「保护数据库不被故障流量打垮」，轻量实现足够且可测试；避免新增依赖。
- **风险与缓解**：自研熔断器要保证并发安全与状态转换清晰 → 用 `AtomicInteger`/`AtomicLong` + synchronized 状态转换，单测覆盖打开/半开/关闭转换；信号量必须在 finally 释放。

### D7 本地缓存失效：复用 RocketMQ 广播消息，不引入 Redis Pub/Sub

- **问题**：多实例本地缓存如何失效？
- **结论**：新增 `post-cache-evict-topic` + `MessageModel.BROADCASTING` 消费组；消费端只移除本地条目。
- **理由**：RocketMQ 已接入并已在 Docker Compose 编排；广播模式天然覆盖全部实例；无需新增监听容器配置。
- **风险与缓解**：广播消息不保证重试补偿 → 预热周期（30s）会检查热点帖存在性并刷新基础数据，提供兜底；本地条目物理 TTL 300s 清理。

### D8 缓存值内容与时间序列化

- **问题**：缓存整个 `PostResponse` 还是只缓存基础数据？时间如何保证一致？
- **结论**：缓存 `PostBaseCache`（基础展示字段 + `commentCount`），使用 Spring 注入的 `ObjectMapper` 序列化/反序列化，保证 `createdAt` 与接口响应格式一致。
- **理由**：`likedByMe` 按用户不同、`likeCount` 已有实时链路，缓存整个响应既会串用户状态又会滞后计数。
- **风险与缓解**：`PostResponse` 增加字段时需同步 `PostBaseCache` 与装配逻辑 → 在 `PostBaseCache` 注释中标注映射关系，任务中检查字段逐一对齐。

### D9 用户资料变化不联动

- **问题**：用户改昵称/头像后详情缓存是否失效？
- **结论**：本期不处理，接受缓存 TTL（30 分钟 + 抖动）内的展示延迟；在文档与 plan 取舍中登记。
- **理由**：需按作者反查其全部帖子缓存键，成本高；个人资料修改频率低，影响面小。
