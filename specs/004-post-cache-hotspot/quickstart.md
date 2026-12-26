# Quickstart: 热点帖子缓存与缓存三防验证

**Feature**: `004-post-cache-hotspot` | **Date**: 2026-12-23

> 前置：后端已启动（`cwd=backend`，`mvn spring-boot:run`），MySQL / Redis / RocketMQ 可用；已登录取得 `Authorization: Bearer <token>`。
> 以下命令中 `$TOKEN`、`$BASE=http://localhost:8080` 为环境变量；Redis 命令通过 `docker exec` 或本机 `redis-cli` 执行（按实际密码加 `-a`）。

## 0. 构建与单测

```bash
cd backend
mvn clean test
```

通过标准：BUILD SUCCESS，新增缓存相关单元测试全部通过（布隆哈希/判定、TTL 抖动、单飞与熔断状态机等）。
前端未改动，无需 `npm run build`；若后续顺带修改前端，补跑 `npm run build`。

## 1. 缓存加速与命中层级

```bash
# 找一个存在的帖子 ID
POST_ID=42

# 首次访问（回源 DB 并回填）
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID

# Redis 中应出现详情键且 TTL 为 1800 + 0~300
redis-cli TTL post:detail:$POST_ID
redis-cli GET post:detail:$POST_ID

# 再次访问（应命中 REDIS，字段与首次完全一致）
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID

# 查看后端日志关键字
#   postCache hit=DB      （首次）
#   postCache hit=REDIS   （再次）
```

**验收**：两次响应 JSON 逐字段一致（含 `createdAt` 格式、`images` 数组、`authorAvatar` 为 null 的情况）；`likedByMe` 用另一个用户账号访问时为该用户自己的状态。

## 2. 写后失效一致性

### 2.1 评论数变化

```bash
curl -s -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"content":"缓存一致性验证评论"}' $BASE/api/posts/$POST_ID/comments

# 紧接着访问详情：commentCount 应为最新值
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID
```

**验收**：日志出现 `postCache evict postId=... reason=COMMENT_ADDED`；详情 `commentCount` 与数据库一致；Redis `post:detail:{id}` 被删除后由下一次读回填。

### 2.2 删帖后返回 404

```bash
# 用作者账号删除测试帖（请自行创建一条测试帖获得 TEST_POST_ID）
curl -s -X DELETE -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$TEST_POST_ID

# 立即访问：404，不得返回缓存中的旧内容
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$TEST_POST_ID
redis-cli EXISTS post:detail:$TEST_POST_ID post:null:$TEST_POST_ID
```

**验收**：响应 `{"code":404,"message":"抱歉，帖子不存在了~"}`；两个键均不存在（或下一次读后 `post:null` 短暂存在）；多实例部署时其他实例日志出现广播消费并移除本地缓存。

## 3. 防穿透验证

```bash
# 3.1 非法 ID：直接 404，无缓存写入
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/0
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/-1
redis-cli EXISTS post:detail:0 post:detail:-1 post:null:0 post:null:-1

# 3.2 随机不存在 ID
for i in $(seq 1 200); do
  ID=$((900000 + i))
  curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$ID > /dev/null
done
# 首次被布隆放行的少量请求回源并写空值缓存；重复请求命中空值
redis-cli TTL post:null:900001

# 3.3 同一不存在 ID 重复请求：第二次起应命中 NULL，不查 DB
redis-cli DEL post:null:900001
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/900001   # 回源一次并写空值
redis-cli EXISTS post:null:900001
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/900001   # 应命中 NULL
```

**验收**：日志中 `hit=BLOOM`、`hit=NULL` 可检索；200 个随机 ID 的数据库回源次数远小于 200（仅布隆假阳性 + 首次建立空值）；`post:bloom` 存在且 `GETBIT` 能验证已有帖子。

## 4. 防击穿验证

### 4.1 普通帖子并发回源唯一

```bash
redis-cli DEL post:detail:$POST_ID
# 并发 200 次请求同一帖子（可用 xargs/ab/JMeter，以下为 xargs 示例）
seq 1 200 | xargs -P 50 -I{} curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID -o /dev/null
```

**验收**：日志中本次只有 1 条 `postCache hit=DB`（同实例由单飞合并；多实例由分布式锁保证全局 1 次），其余为 `hit=REDIS` 或等待后命中；所有请求返回成功。分布式锁键在请求结束后已释放（`EXISTS post:rebuild:lock:{id}` 为 0）。

### 4.2 热点识别与本地缓存

```bash
# 重置排行榜后快速请求同一帖子制造热度（注意：热度上报周期默认 10s）
redis-cli DEL post:hot:rank
for i in $(seq 1 2000); do
  curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID -o /dev/null
done
sleep 35   # 等待热度上报 + 预热任务
# 删掉 Redis 详情缓存，验证本地热点仍可命中
redis-cli DEL post:detail:$POST_ID
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID
```

**验收**：`post:hot:rank` 中该帖排名靠前；预热后日志出现 `postCache hit=LOCAL`；删除 Redis 详情键后短时间仍能命中本地返回；热点排行配置见 `app.post-cache.hot-top-n`。

### 4.3 逻辑过期异步刷新

把 `POST_CACHE_HOT_LOGICAL_TTL_SECONDS` 调小（如 5）重启，重复 4.2 使帖子进入本地热点；等待 6 秒后并发请求：

```bash
seq 1 100 | xargs -P 50 -I{} curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID -o /dev/null
```

**验收**：请求立即返回（耗时接近本地命中）；后台只触发一次刷新（日志 `refreshSuccess` 计数 +1）；刷新完成后缓存数据更新。

## 5. 防雪崩与降级验证

### 5.1 TTL 抖动

```bash
for i in 1 2 3 4 5; do
  curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID -o /dev/null
  redis-cli TTL post:detail:$POST_ID
done
```

结合批量帖子测试：不同 key 的 TTL 在 1800–2100 之间分散，而非全部 1800。

### 5.2 Redis 故障降级

```bash
# 先按 4.2 让帖子进入本地热点
docker stop <redis-container>
# 热点帖子：仍应返回详情（日志 hit=DEGRADE_LOCAL）
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID
# 非热点帖子：并发请求超过 db-fallback-max-concurrency（默认 50）时应出现 503
seq 1 200 | xargs -P 100 -I{} curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/<NON_HOT_ID>
# 恢复 Redis
docker start <redis-container>
# 等待熔断窗口（默认 30s）后再次访问，日志应出现 circuit=CLOSED / 命中恢复
```

**验收**：Redis 停机期间无 500 未处理异常；热帖仍可用；过载请求返回 `{"code":503,"message":"系统繁忙，请稍后再试"}`；熔断打开与恢复日志各一条；Redis 恢复后缓存链路恢复。

## 6. 冷启动预热验证

```bash
# 让排行榜已有 Top N（先完成 4.2），重启后端
redis-cli DEL post:detail:$POST_ID
# 重启后等待 hot-refresh-initial-delay-ms（默认 10s）再访问详情
curl -s -H "Authorization: Bearer $TOKEN" $BASE/api/posts/$POST_ID
```

**验收**：预热任务已提前回填 `post:detail:{id}` 与本地热点条目，访问命中本地/Redis，无需等请求回源。

## 7. 可观测日志检查

```bash
# 后端日志中应能按以下关键字检索（示例）
grep -E "postCache (hit|evict|circuit|degrade)|postCacheStats" <backend-log>
```

**验收**：`postCacheStats` 周期输出各命中层级/拦截/回源/降级次数与 `hitRate`；日志不含密码、token、完整邮箱等敏感信息。
