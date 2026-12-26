# Contracts: 热点帖子缓存与缓存三防

**Feature**: `004-post-cache-hotspot` | **Date**: 2026-12-23

> 本特性**不新增接口、不修改请求参数与响应结构**；外部契约仅补充 `GET /api/posts/{id}` 的缓存行为与 503 降级失败样例。
> 接口文档按项目固定三段式更新：基本信息 → 请求参数 → 响应数据。

## 1. 外部接口：`GET /api/posts/{id}`

### 1.1 基本信息

> 请求路径：`/api/posts/{id}`
>
> 请求方式：GET
>
> 接口描述：查询单条帖子详情。基础展示数据优先读缓存（本地热点缓存 → Redis），未命中回源数据库；点赞数与当前用户点赞状态仍实时获取
>
> 是否鉴权：是（未登录或 token 失效返回 HTTP 401，沿用既有拦截器）

### 1.2 请求参数

参数格式：路径参数（与既有契约一致，无变更）

| 参数名 | 类型 | 是否必须 | 备注 |
| --- | --- | --- | --- |
| id | number | 必须 | 帖子 ID；`<= 0` 按帖子不存在返回 404；非数字由框架返回参数错误 |

请求参数样例：

```
/api/posts/42
```

### 1.3 响应数据

成功响应：`code=200`，`data` 为 `PostResponse`（字段与 §5.3、§5.11 完全一致，`comments` 恒为空数组）。
**差异点**：结果可能来自本地缓存 / Redis 缓存 / 数据库回源，但三者在字段、类型、时间格式上必须一致。

响应数据样例（成功，与既有样例一致）：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 42,
    "userId": 52,
    "authorName": "张三",
    "authorAvatar": null,
    "content": "北欧原木风客厅效果图，采光比想象中好很多。",
    "images": [
      "https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/uploads/a3f9.png"
    ],
    "likeCount": 12,
    "commentCount": 5,
    "likedByMe": true,
    "createdAt": "2026-10-14T11:00:00",
    "comments": []
  }
}
```

失败响应（业务错误：HTTP 200 + `body.code` 非 200）：

| 场景 | body.code | body.message | 说明 |
| --- | --- | --- | --- |
| 帖子不存在 / 已删除 / ID `<= 0` / 布隆拦截 / 空值缓存命中 | 404 | 抱歉，帖子不存在了~ | 文案与改造前一致，不区分「不存在」与「已删除」 |
| 高并发回源过载（Redis 熔断/不可用且回源并发达上限） | 503 | 系统繁忙，请稍后再试 | 仅受控降级时出现；快速失败保护数据库 |

过载失败样例：

```json
{
  "code": 503,
  "message": "系统繁忙，请稍后再试",
  "data": null
}
```

鉴权失败：未登录 / token 失效仍为 HTTP 401（既有约定，非业务错误体）。

### 1.4 行为约定（供接口文档备注）

- 缓存命中不改变响应结构；`likedByMe` 永远按当前登录用户实时计算，不复用其他用户的缓存结果。
- `likeCount` 仍由 C-13 实时点赞链路提供，不随帖子详情缓存滞后。
- 删帖、评论/回复/删除评论在事务提交后使该帖详情缓存失效，下一次读取回填最新数据；并发下最坏情况出现一次回源。

## 2. 内部契约：缓存键与值

| 项 | 约定 |
| --- | --- |
| 详情键 | `post:detail:{postId}`（String JSON），TTL = `detail-ttl-seconds + random(0, ttl-jitter-seconds)` |
| 空值键 | `post:null:{postId}`（String `"1"`），TTL = `null-ttl-seconds + random(0, null-jitter-seconds)` |
| 重建锁 | `post:rebuild:lock:{postId}`，`SET key instanceId:uuid NX PX rebuild-lock-ttl-ms`；释放走 Lua 值比对脚本 |
| 布隆位图 | `post:bloom`（Bitmap），`SETBIT post:bloom (hash(postId) % bloom-bits) 1` |
| 热点排行 | `post:hot:rank`（ZSet），member=`postId`，score=窗口热度 |
| 缓存值结构 | `PostBaseCache`：`id, userId, authorName, authorAvatar, content, images[], createdAt, commentCount` |

**不缓存**：`likeCount`、`likedByMe`、`comments`。

## 3. 内部契约：失效广播消息

| 项 | 约定 |
| --- | --- |
| Topic | `post-cache-evict-topic` |
| Consumer Group | `post-cache-evict-consumer` |
| 消费模式 | BROADCASTING（每实例消费） |
| 消息类 | `com.housedesign.dto.message.PostCacheEvictMessage` |
| 字段 | `Long postId`、`String reason`（`DELETE_POST` / `COMMENT_ADDED` / `COMMENT_REPLIED` / `COMMENT_DELETED`）、`Long timestamp` |
| 消费语义 | 从本实例本地热点缓存移除 `postId`；幂等、可重复消费 |
| 发送失败 | 不阻塞/不回滚主写事务，记 warn；预热周期与本地物理 TTL 兜底 |

## 4. 内部契约：Redis 异常与降级语义

| 状态 | 行为 |
| --- | --- |
| Redis 正常、缓存命中 | 直接返回缓存数据（本地 / Redis 命中分别记日志层级） |
| Redis 正常、缓存缺失 | 布隆 → 互斥重建 → 回源 DB → 回填（正常/空值） |
| Redis 单次异常 | 记一次熔断失败计数；请求走降级链路（本地热点缓存命中可直接返回，否则受控回源 DB） |
| 连续失败达阈值 | 熔断打开 `redis-circuit-open-seconds`；期间跳过 Redis，仅本地 + 受控 DB 回源 |
| 打开窗口结束 | 半开：放行少量探测请求访问 Redis；成功则关闭熔断，失败则重新打开窗口 |
| DB 回源并发达上限 | 立刻抛 `BusinessException(503, "系统繁忙，请稍后再试")`，不排队不阻塞 |
| 布隆组件异常 | fail-open：不拦截，继续走后续缓存/DB 链路并记 warn |
| 广播发送失败 | 记 warn，不影响写成功与否 |

## 5. 内部契约：日志与统计

**命中层级日志字段**（结构化拼接，info 级别，失败/降级用 warn）：

| 关键字 | 含义 |
| --- | --- |
| `postCache hit=LOCAL` | 本地热点缓存命中（含逻辑过期命中） |
| `postCache hit=REDIS` | Redis 详情缓存命中 |
| `postCache hit=NULL` | 空值缓存命中（防穿透拦截） |
| `postCache hit=BLOOM` | 布隆过滤器拦截 |
| `postCache hit=DB` | 回源数据库成功并回填 |
| `postCache hit=DEGRADE_LOCAL` | Redis 异常/熔断，降级本地命中 |
| `postCache hit=DEGRADE_DB` | Redis 异常/熔断，降级回源数据库 |
| `postCache degrade=OVERLOAD` | 回源并发超限快速失败 503 |
| `postCache circuit=OPEN` / `circuit=CLOSED` | 熔断打开 / 恢复 |

**周期统计日志**（`PostHotRefreshJob` 或独立统计输出，info 级别，每分钟或每个预热周期）：

```text
postCacheStats localHit=... redisHit=... nullHit=... bloomHit=... dbLoad=... degradeDb=... overload=... refreshSuccess=... refreshFail=... hitRate=...%
```

日志合规：只输出 `postId`、命中层级、耗时、原因，不输出用户身份敏感信息、不输出完整异常堆栈到业务日志（只在必要处 warn 摘要）。
