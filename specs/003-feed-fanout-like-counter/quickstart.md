# Quickstart: 高并发关注动态流与点赞计数改造 验证指南

**Feature**: `003-feed-fanout-like-counter`

## 前置条件

1. 更新后的 `deploy/docker-compose.yml` 已包含 `rocketmq-namesrv`、`rocketmq-broker`，执行：
   - `cwd=deploy`：`docker compose up -d --build`
   - `docker compose ps` 确认 mysql / redis / rocketmq-namesrv / rocketmq-broker / backend 正常运行。
2. 已对存量库执行 [data-model.md](./data-model.md) 第四节的增量 DDL（新建环境由 `house_design.sql` 直接生效）。
3. 后端配置：确认环境变量 `ROCKETMQ_NAME_SERVER=rocketmq-namesrv:9876`；测试推/拉模式可设置 `FEED_FANOUT_THRESHOLD`（默认 100000，测试时可设为 `1` 或 `2`）。
4. 后端启动：`cwd=backend`，`mvn spring-boot:run`（或 IDEA 启动）。
5. 前端启动：`cwd=frontend`，`npm run dev`，访问 `http://localhost:5173`。
6. 准备测试账号 A、B、C（均完成登录）；可用 `redis-cli -a <password>` 检查缓存键。

## 自动化检查

```bash
# 后端（cwd=backend）
mvn clean test

# 前端（cwd=frontend）
npm run build
```

## 端到端冒烟步骤

### 1. 普通作者写扩散与游标关注流（US1）

1. A 关注 B（此时 B 粉丝数 ≤ 阈值，走 PUSH）。
2. B 发布一条新帖 → 等待 1–3 秒（中继 + 消费）：
   - Redis：`ZRANGE feed:inbox:{A.id} 0 -1 WITHSCORES` 应包含 B 的新帖 ID，score 为发布时间毫秒。
   - MySQL：`SELECT status, cursor_follower_id FROM t_feed_outbox WHERE post_id = <B 新帖 ID>` 应为 `status=2`（DONE）。
3. A 打开小圈「关注」Tab：新帖出现且按时间倒序；导航「小圈」红点出现；`GET /api/notifications/summary` 的 `feedUnread ≥ 1`。
4. A 首次加载关注流（无 `cursor`）：响应包含 `records/nextCursor/hasMore`；`t_follow_feed_read` 水位推进；红点消失。
5. 记录 `nextCursor`，B 再发一条新帖，A 用旧 `nextCursor` 请求下一页：第一页已展示帖子不重复、旧帖不遗漏；`feedUnread` 因新帖重新变为 ≥ 1。
6. A 翻页（带 `cursor`）后检查 `t_follow_feed_read.last_read_at` 未再变化。
7. 关注历史帖与取关：
   - 新账号 D 关注 B（B 已有历史帖）→ D 打开关注流能看到 B 的近期历史帖，但 `feedUnread` 不因历史帖增加。
   - A 取消关注 B → A 的关注流不再出现 B 的帖子，`feedUnread` 不再计入 B。
8. 删除帖子：B 删除刚发布的帖子 → A 刷新关注流该帖消失；未读数不包含已删帖。
9. 翻页期间异常：传入 `cursor=bad` → `code=400`「游标格式错误」。

### 2. 超大 V 读扩散与混合时间线（US2）

1. 将 `FEED_FANOUT_THRESHOLD` 调低（如 `1`）并重启后端；确保 A 关注 B 后 B 的粉丝数 > 阈值。
2. B 发布新帖：
   - MySQL：`SELECT delivery_mode FROM t_post WHERE id = <新帖 ID>` 应为 `1`（PULL）；`t_feed_outbox` 无该帖记录。
   - Redis：`ZRANGE feed:inbox:{A.id} 0 -1` 不包含该帖 ID。
3. A 打开关注流：仍能看到 B 的新帖（服务端实时合并拉取），`feedUnread` 计入该帖；首次加载后清零。
4. 让普通作者 C（粉丝数 ≤ 阈值）发帖 → A 的关注流同时包含 B（拉）与 C（推）的帖子，按 `createdAt` 倒序、同时间按 `id` 倒序；用游标连续翻页不重不漏。
5. 阈值回溯验证：将阈值调回较高值后，B 之前已标记 `delivery_mode=1` 的帖子仍走拉取、不补写收件箱；B 之后的新帖按新阈值走推模式；A 的关注流两帖均可见且不重复。
6. 检查 `feed:pull_authors:{A.id}` 包含 B；A 取关 B 后该集合移除 B，关注流不再出现 B 的帖子。

### 3. 点赞实时、并发与有序（US3）

1. 普通单用户：
   - A 对帖子 P 点赞 → 响应 `{ likeCount: N+1, liked: true }`；再次点击 → `{ likeCount: N, liked: false }`。
   - 帖子列表与详情中 P 的 `likeCount/likedByMe` 与响应一致。
2. 并发不同用户点赞（可用简单循环/压测工具，100–1000 并发）：
   - 记录初始 `like:count:{P}`，发起 M 个不同用户的点赞请求，全部成功后 `GET like:count:{P}` 应为 `初始值 + M`。
   - 等待延迟回写窗口（默认 10s + 缓冲）后：`SELECT like_count FROM t_post WHERE id=P` 等于缓存值；`SELECT COUNT(*) FROM t_post_like WHERE post_id=P` 等于缓存值。
3. 同一用户连点（顺序/并发）：
   - 同一用户快速发送偶数次点赞切换（如 10 次），最终响应与 `SISMEMBER like:user:{userId} P`、`t_post_like` 中该用户记录一致（偶数次回到未赞）。
   - 检查 RocketMQ 顺序消费无异常日志。
4. 帖子不存在：`POST /api/posts/999999/like` → `code=404`。
5. 缓存回源：`DEL like:count:{P}` 后刷新帖子列表/详情 → 展示回源 DB 计数不报错；再次点赞会重新回填计数。

### 4. 故障降级、扇出不丢与定时对账（US4）

1. 扇出故障恢复：
   - 发帖后立即停止 `rocketmq-broker`（或暂停消费者），确认 `t_feed_outbox` 存在 `status=0/1` 的任务；恢复后等待中继重试，任务变为 `DONE`，粉丝收件箱出现该帖且仅一条。
   - 消费中途重启消费者：任务从 `cursor_follower_id` 续跑，最终完成且收件箱无重复条目（`ZCARD` 与预期一致）。
2. 点赞消息失败降级：停止 `rocketmq-broker` 后执行点赞 → 接口仍返回成功（同步降级写 `t_post_like`），恢复后检查最终关系正确、计数经回写/对账一致；若同时模拟数据库不可用，接口返回 `code=503` 且无半截状态。
3. Redis 不可用降级：停止 `redis` 容器后访问关注流与点赞 → 关注流回退数据库查询、点赞回退同步写库（功能可用，日志出现降级 warn）；恢复 Redis 后重新回填缓存。
4. 对账修复：
   - 人为制造漂移，例如 `SET like:count:{P} 99999` 并 `UPDATE t_post SET like_count=88888 WHERE id=P`。
   - 等待对账周期（默认 60s，可用配置调短）→ 任务以 `SELECT COUNT(*) FROM t_post_like WHERE post_id=P` 为准，同时修正 `t_post.like_count` 与 `like:count:{P}`；日志记录修复前后值。
5. 查看 `t_feed_outbox` 是否存在长期 `FAILED` 任务；`like:hot` 过期成员按窗口清理。

### 5. 回归与文档一致性

1. `GET /api/posts`（全部/我的）仍为页码分页且响应字段不变；帖子详情、评论、评论点赞、删除、发帖功能正常。
2. `GET /api/notifications/summary` 字段不变，`followUnread`/`messageUnread` 行为不变。
3. 核对 `docs/接口文档.md` 与 `contracts/feed-api.md`、`docs/数据库设计.md` 与 `house_design.sql`、`docs/部署文档.md` 与 `deploy/docker-compose.yml` 字段/配置逐字一致。
4. 记录 `mvn clean test` 与 `npm run build` 结果，作为交付说明。
