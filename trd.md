# 筑梦家 · 技术方案文档（trd.md）

> SOP 共享文件之一 · 版本：v0.1.0 · 状态：**已评审（2026-12-25 人工确认：接受 api.yaml 过渡条款，契约 v0.1.0 冻结）**
> 初始化日期：2026-12-25 · 维护角色：Architect Agent
> 基线来源：README.md、docs/部署文档.md、docs/数据库设计.md（设计特征与 Redis 键设计）、docs/需求文档.md §1.3、specs/003、specs/004
> 关联文档：prd.md、api.yaml、db_schema.sql、rules.md、task_board.md
> 说明：本文是现有系统架构与关键设计决策的盘点与固化，作为后续架构评审与契约变更的基线；与代码不一致处由 Architect 更新本文并升版本。

---

## 1. 系统架构

```text
浏览器（Vue 3 SPA）
  │  http://<IP>:<port>（线上）/ http://localhost:5173（开发，Vite 代理 /api）
  ▼
nginx 容器（唯一入口，前后端同源）
  ├─ /            → 前端 dist 静态资源
  └─ /api/…       → 反代 backend:8080（同源，免 CORS）
        │
        ▼
backend 容器（Spring Boot 3.2.5 / JDK 17，prod profile + 环境变量注入）
  ├─ mysql 容器（业务数据权威，17 张表）
  ├─ postgres 容器（pgvector 向量索引 kb_chunk_vector，可重建）
  ├─ redis 容器（限流 / 验证码 / 黑名单 / 缓存 / 收件箱 / 点赞计数）
  └─ rocketmq 容器（namesrv + broker：扇出 / 顺序 / 延迟 / 广播消息）

外部依赖：腾讯云 COS（唯一文件存储）、QQ 邮箱 SMTP（邮箱验证码）、阿里云百炼（生成 / 对话 / Embedding / Rerank）
```

关键原则：

1. **前后端同源**：nginx 统一入口，前端与 API 同域名，不触发浏览器跨域。
2. **配置全外置**：地址、口令、密钥一律经环境变量注入，`.env` 不进镜像。
3. **生产 fail-fast**：密钥类配置在 prod 下无默认值，缺失直接启动失败，杜绝回退开发默认值。

---

## 2. 技术栈

| 端 | 技术 | 用途 |
| --- | --- | --- |
| 后端 | Spring Boot 3.2.5 / JDK 17 | Web 服务、内嵌 Tomcat、异步生成线程池 |
| 后端 | MyBatis-Plus | ORM（BaseMapper + LambdaQueryWrapper + 分页插件 maxLimit=50） |
| 后端 | JWT（jjwt） | 登录鉴权 + 归属校验（拦截器 + ThreadLocal） |
| 后端 | Redis 7（Lettuce） | 限流 / 验证码 / 黑名单 / 生成锁 / 收件箱 / 点赞计数 / 缓存 |
| 后端 | MySQL 8 / BCrypt | 业务数据存储 / 密码加密 |
| 后端 | RocketMQ | Feed 扇出、点赞顺序落库、计数延迟回写、缓存失效广播（C-14） |
| 后端 | PostgreSQL 16 + pgvector | 知识库向量存储与 HNSW 近似检索（第二数据源） |
| 后端 | Spring WebFlux WebClient | 调用外部文生图 / 下载图片（签名 URL 用 `URI.create(url)` 重载） |
| 后端 | LangChain4j 1.0.1-beta6 | 声明式 AI Service + 原生 ChatModel 多模态接入 |
| 后端 | Apache Tika / springdoc-openapi / Actuator | 文档解析 / 接口文档 / 健康探针 |
| 前端 | Vue 3.5 + Vite 5 + Element Plus | SPA 界面 |
| 前端 | Pinia / Vue Router / Axios | 状态 / 路由 / 请求拦截器 |
| 前端 | SCSS 设计令牌 | 「编辑杂志 · 建筑工作室」设计体系 |
| AI | 百炼 Qwen3-VL-Plus / wanx2.1-t2i-turbo / text-embedding-v3 / gte-rerank-v2 | 户型识别与对话 / 生图 / 向量 / 精排 |
| 部署 | Docker Compose + Nginx | 编排、静态托管、反代、自动备份 |

---

## 3. 模块划分与分层

### 3.1 后端（`backend/src/main/java/com/housedesign/`）

| 包 | 职责 |
| --- | --- |
| `controller` | 薄层：收参（DTO + `@Valid`）→ 调 Service → 包 `Result`；禁止注入 Mapper、禁止写业务逻辑 |
| `Service` + `Service/impl` | 业务逻辑、事务边界、归属校验、缓存 / MQ 编排 |
| `mapper` | MyBatis-Plus `BaseMapper`，复杂查询用注解 / XML |
| `entity` | 与表一一对应 |
| `dto/request`、`dto/response` | 入参 / 出参对象，不复用实体 |
| `common` | `Result`、全局异常处理、`UserContext`、限流、验证码、黑名单、AI / 缓存组件 |
| `config` | Web（拦截器与白名单）、MyBatis-Plus、OpenAPI、线程池、AI、PgVector 等配置 |
| `interceptor` | `JwtInterceptor`：验签 → 黑名单 → 单端互踢校验 → 写入 `UserContext`，`afterCompletion` 清理 |
| `job` / `consumer` | 定时对账、预热、MQ 消费 |
| `Utils` | `final` 静态工具类（JwtUtil 等） |

### 3.2 前端（`frontend/src/`）

`api/` 接口封装 · `views/` 页面 · `stores/` Pinia · `router/` 路由 · `styles/` 设计令牌 · `layout/` 主框架。

---

## 4. 权限模型

- **认证**：JWT（有效期 7 天），请求头 `Authorization: Bearer <token>`。
- **免鉴权白名单**（`WebConfig`）：`/api/auth/login`、`/api/auth/register`、`/api/auth/email/code`、`/api/auth/email/login`、`/swagger-ui.html`、`/swagger-ui/**`、`/v3/api-docs/**`、`/actuator/**`。
- **用户上下文**：拦截器校验通过后 `UserContext.setUserId(userId)`；所有资源归属一律取 `UserContext.getUserId()`，不信任前端传参。
- **越权语义**：资源不存在与越权统一返回 404，防枚举探测。
- **令牌失效**：
  - 登出 / 改密：`jwt:blacklist:{sha256(token)}` 黑名单，TTL = token 剩余有效期；
  - 单端互踢（A-12）：`login:active:{userId}` 存当前唯一有效 token 指纹，登录覆盖、拦截器比对，被踢端 401。
- **登录限流（S-3）**：账号维度 `login:fail:{username}` 连续失败 5 次锁 10 分钟；IP 维度 `login:ip:fail:{ip}` 失败 20 次锁 10 分钟（登录成功不清零）；用户不存在不记账号计数 + dummy BCrypt 拉平耗时，防用户名枚举。
- **角色**：当前单角色（普通用户），管理员角色与内容治理未实现（见 prd.md Q-1）。

---

## 5. 数据架构

- **MySQL 8（`house_design`，17 张表）**：业务数据权威；结构快照见 `db_schema.sql` 第一部分。
- **PostgreSQL 16 + pgvector（`kb_vector`，1 张表）**：`kb_chunk_vector` 存 1024 维向量与 HNSW 余弦索引，与 MySQL `t_kb_chunk` 靠 `chunk_id` 逻辑关联，不做跨库外键。
- **全部逻辑外键**：无数据库级外键约束，完整性由应用层保证；代价是删除用户 / 项目可能产生孤儿数据（见 §14 技术债）。
- **冗余计数器**：`t_post.like_count`、`t_post.comment_count`、`t_conversation.low_unread/high_unread`；写入路径同步或由对账任务修正，最终事实以明细表为准。
- **JSON / LONGTEXT 列**：`t_post.images`、`t_post_comment.images` 为 JSON 字符串；`t_generated_model.scene_config` 为 photo-tour v2 整套漫游 JSON（LONGTEXT），不拆房间子表。
- **状态字段**：`t_generated_model.status` 用字符串枚举 `PENDING/PROCESSING/SUCCESS/FAILED`；`t_kb_document.status` 为 `PENDING/PARSING/INDEXING/READY/FAILED`。
- **规划中未落库**：`t_ai_session`、`t_ai_message`（A-13 详设已定，未实现，不在 `db_schema.sql` 快照内）。

---

## 6. 事务与数据一致性

| 场景 | 一致性设计 |
| --- | --- |
| 删帖（C-3） | `@Transactional` 内按序级联删除：评论点赞 → 评论 → 帖子点赞 → 帖子，无孤儿数据 |
| 删评论（C-6） | 事务级联删除子回复及其点赞；`comment_count` 以 `GREATEST(..., 0)` 原子回减，不为负 |
| 发帖扇出（C-13） | 发帖与写 `t_feed_outbox` 同事务；中继投递 MQ，消费端分页写收件箱并回写 `cursor_follower_id` 断点续跑；超过最大重试置 FAILED 并告警 |
| 点赞计数（C-13） | `t_post_like` 为唯一事实源；Redis 计数实时返回，顺序消息按用户有序落库，延迟消息绝对回写 `t_post.like_count`，`LikeReconcileJob` 定时对账修正 |
| 知识库跨库（§8） | 写向量与写正文不在同一事务，保证最终一致：删除 / 重建时**先清 PG 向量再更新 MySQL 状态**，失败由重试或对账补偿 |
| 缓存失效（C-14 规划） | 写操作事务提交后删除 `post:detail:*` 与 `post:null:*`，并经广播主题清理各实例本地热点缓存；消息丢失由 30 秒预热与本地 TTL 兜底 |
| 验证码 / 限流 | Redis 原子操作（SETNX 占位、Lua INCR+EXPIRE）；Redis 计数不持久化，重启清零可接受 |

---

## 7. 并发控制与幂等

| 机制 | 应用点 |
| --- | --- |
| `@NoRepeatSubmit` | 注册接口 5 秒防重，重复提交 409「操作太频繁，请稍后再试」 |
| Redis SETNX `generation:active:{projectId}` | 同一项目防并发生成，TTL 1800s、终态释放，冲突 409 |
| 数据库唯一索引 + 捕获 `DuplicateKeyException` | 注册用户名 / 邮箱占用、点赞 `UNIQUE(post_id, user_id)`、`UNIQUE(comment_id, user_id)`、`uk_code_tier`、会话 `uk_pair` 等并发兜底 |
| Redis Lua 原子脚本 | 点赞切换（`like:user:{userId}` + `like:count:{postId}`）、登录失败计数、互斥锁校验释放 |
| RocketMQ 顺序消息（key = userId） | 同一用户点赞 / 取消点赞按序落库，消费端 `INSERT IGNORE / DELETE` 幂等 |
| 顺序消息 + 版本号 | `like:version:{postId}` 保护延迟回写，防旧值覆盖新值；`like:flush:scheduled:{postId}` 防抖 |
| 实例内单飞 + 跨实例 `SET NX PX` + 双重检查（C-14） | 缓存缺失重建仅一个请求回源 DB；逻辑过期立即返回旧值 + 后台单飞刷新 |
| 广播消息（C-14） | `post-cache-evict-topic` 广播到全部实例清本地热点缓存 |
| 切换式接口语义 | 点赞 / 取消点赞为幂等切换，重复调用结果收敛 |

---

## 8. 缓存设计（Redis + 本地热点缓存）

- Redis 键全量登记见 `docs/数据库设计.md`「Redis 键设计」，按用途分组：
  - 登录限流：`login:fail:*`、`login:ip:fail:*`；
  - 邮箱验证码：`email:code/limit/daily/fail:*`；改密：`pwd:*`；绑定邮箱：`bind:email:*`；
  - 会话与令牌：`jwt:blacklist:*`、`login:active:*`、`ai:memory:*`；
  - Feed 与点赞（C-13）：`feed:inbox:*`、`feed:pull_authors:*`、`feed:tier:synced`、`like:count:*`、`like:user:*`、`like:version:*`、`like:flush:scheduled:*`、`like:hot`、`like:reconcile:lock`；
  - 热点帖子缓存（C-14，实现中：Phase 3–4 完成，Phase 5–7 待实现）：`post:detail:*`、`post:null:*`、`post:rebuild:lock:*`、`post:bloom`、`post:hot:rank`。
- **C-14 读链路**：本地热点缓存（Top N 有界、逻辑过期）→ Redis 详情缓存（TTL 1800s + 随机 0–300s 抖动）→ MySQL；`likeCount` / `likedByMe` 不入帖子缓存，仍走 C-13 实时链路。
- **缓存三防**：防穿透（非法 ID 直接 404、布隆过滤器 `post:bloom`、空值缓存 `post:null:*`）；防击穿（单飞 + 互斥锁 + 双重检查 + 定时 / 冷启动预热）；防雪崩（TTL 抖动、Redis 连续失败 5 次熔断 30s、回源 DB 全局并发上限 50，超限 503）。
- **降级**：布隆异常 fail-open；Redis 熔断时热点走本地旧值、非热点受控回源；广播失败不影响主写流程。
- **约束**：本地热点缓存为实例级内存结构，不建 MySQL 表。

---

## 9. 消息队列（RocketMQ）

| 主题 | 类型 | 用途 | 关键设计 |
| --- | --- | --- | --- |
| `feed-fanout-topic` | 普通 | 发帖扇出写收件箱 | 由 `t_feed_outbox` 中继投递，消费端分页拉粉丝批量 ZADD，进度回写支持断点续跑与重试 |
| `like-relation-topic` | 顺序（key=userId） | 点赞 / 取消点赞落库 `t_post_like` | 同一用户有序，消费端幂等 |
| `like-count-flush-topic` | 延迟 | Redis 点赞计数绝对回写 `t_post.like_count` | 版本号保护 + 防抖标记，对账任务兜底 |
| `post-cache-evict-topic` | 广播（消费组 `post-cache-evict-consumer`） | 多实例本地热点缓存失效（C-14 规划） | 消息体 `{postId, reason, timestamp}`；Topic / 订阅组由 RocketMQ 自动创建 |

- 配置：`ROCKETMQ_NAME_SERVER`（prod 无默认值）；outbox 重试上限与超时阈值见 `docs/部署文档.md` §2。
- 降级：MQ 发送失败重试后同步落库；Redis / MQ 全部失败返回 503，不静默丢数据。

---

## 10. 异步任务与定时任务

- **生成线程池**（两段）：
  - `generationExecutor`（编排，2 核 / 4 峰 / 队列 20，AbortPolicy，队列满返回 503 且任务置 FAILED，优雅停机）；
  - `roomImageExecutor`（单房间生图，4 核 / 6 峰 / 队列 50，满时 CallerRuns 退化为串行）。
- **生成状态机**：`PENDING → PROCESSING → SUCCESS / FAILED`；35 分钟无进展由对账置 FAILED 兜底；长任务刷新 `updated_at`，对账前查 Redis 占位。
- **定时任务**：
  - `LikeReconcileJob`：以 `t_post_like` 的 `COUNT(*)` 为最终事实修正 `t_post.like_count` 与 `like:count:*`，分布式锁 `like:reconcile:lock` 防多实例重复执行；
  - `FeedTierSyncJob`：同步作者跨阈值后的推 / 拉分层；
  - outbox 中继任务：扫描待投递 / SENT 超时任务重发；
  - `PostHotRefreshJob`、`PostBloomInitJob`（C-14 规划）：热点预热、排行衰减裁剪、布隆启动重建。
- **知识库入库**：异步入库状态机（PENDING → PARSING → INDEXING → READY / FAILED），前端 3 秒轮询。

---

## 11. 异常处理

- 统一响应 `Result{code, message, data}`；业务失败抛 `BusinessException(code, message)`，由 `GlobalExceptionHandler` 包装为 HTTP 200 + `code` 非 200。
- **仅鉴权失败返回 HTTP 401**（`JwtInterceptor` 直接写 401 JSON）。
- 全局异常映射：参数校验 / 类型转换 / 缺参 / 上传超限 → 400；资源不存在（`NoResourceFoundException`）→ 404；未预期异常 → 500「服务器内部错误，请稍后重试」。
- 外部依赖失败转译：AI 429 / 超时 / 5xx → 503；SMTP 未配置或发信失败 → 503；点赞 / Feed Redis、MQ 故障降级，全部失败 → 503。
- 日志：禁止明文密码、验证码、完整邮箱（邮箱掩码）；敏感配置不入日志。

---

## 12. 接口契约与幂等约定

- 唯一契约源 `api.yaml`（OpenAPI 3.0.3）；迁移过渡期见 `rules.md` §4.1。
- 版本与变更：`x-contract-status.version` 记录契约版本，`frozen` 标记冻结状态；变更走 `rules.md` §8 契约变更流程，须记录变更原因、影响范围与兼容方案。
- 通用约定：统一 `Result`、分页 `pageNum/pageSize`（默认 20、最大 50）、时间格式 `yyyy-MM-dd'T'HH:mm:ss`、图片为 COS 公网 URL。
- 幂等性：注册防重 409；点赞切换收敛；MQ 消费幂等；生成任务并发 409；缓存重建单飞。

---

## 13. 安全设计

- 密码仅存 BCrypt；JWT 密钥 `JWT_SECRET` 环境变量注入（生产必须覆盖默认值）。
- 邮箱掩码返回（`/api/auth/me` 的 `maskedEmail`）；改密收件地址由后端按 userId 查库，不接受前端传邮箱。
- 登录限流 + 邮箱验证码频控（60s 间隔、日上限、错 5 次锁定）+ 单端互踢 + 登出 / 改密黑名单。
- 上传：扩展名白名单（jpg/jpeg/png/gif/webp 与知识库文档类型）+ UUID 重命名 + 单文件 20MB 上限；Magic Number 校验待补（见 prd.md Q-6）。
- AI：用户文本经 `PromptSanitizer` 清洗并包裹收敛提示词注入；图片下载 20MB 缓冲 / 字节双上限与 `image/*` 类型校验。
- 存储：腾讯云 COS 为唯一后端，启动 fail-fast 校验密钥，不做本地回退。
- 配置：`.env` 与本地配置文件在 `.gitignore` 中；禁止硬编码密钥、账号、内网地址。

---

## 14. 部署方案

- **编排**（`deploy/docker-compose.yml`）：`nginx`、`backend`、`mysql`、`mysql-backup`、`postgres`、`redis`、`rocketmq-namesrv`、`rocketmq-broker`；数据卷 `mysql-data`、`redis-data`、`pg-data` 及 RocketMQ 存储卷。
- **启动顺序**：由 healthcheck 编排——MySQL / PostgreSQL / Redis 就绪 → 后端健康（actuator 聚合校验 MySQL + Redis）→ Nginx 挂载流量。
- **运维**：容器显式 `TZ=Asia/Shanghai`；日志 json-file 轮转；后端优雅停机；`mysql-backup` 每日 `mysqldump --databases` 备份保留 7 份；PostgreSQL 首启启用 pgvector 扩展。
- **发布**：改 `.env` 或镜像内容后必须 `docker compose up -d --build`；看日志 `docker compose logs -f backend`。
- **环境变量**：全量见 `docs/部署文档.md` §2（数据库、Redis、RocketMQ、Feed、缓存、COS、SMTP、百炼、JWT）。

---

## 15. 非功能指标（摘自 prd.md）

- 列表接口响应 < 500ms；生成任务异步化不阻塞主请求（N-4）。
- 关注流首页 P95 < 300ms；点赞切换 P95 < 150ms；普通作者发帖后在线粉丝 5 秒内可见；点赞计数与 DB 最终一致（N-10）。
- 热点帖子详情本地命中 P95 < 50ms、普通缓存命中 P95 < 80ms；缓存过期瞬间 500 并发回源 DB 恰为 1 次；Redis 停机时已预热热点 100% 可读（N-11，C-14 规划）。

---

## 16. 已知风险与技术债

| 风险 / 技术债 | 影响 | 现状 / 处置 |
| --- | --- | --- |
| 逻辑外键无级联 | 删用户 / 项目产生孤儿数据 | 软删除与级联清理未做（docs/数据库设计.md 加固项） |
| 冗余计数器漂移 | 计数与明细不一致 | 写入路径事务 + C-13 对账任务；评论计数 `GREATEST` 回减 |
| Redis 计数不持久化 | 重启后限流计数清零 | 已知取舍；生产可开 AOF/RDB 或改持久化限流器 |
| RocketMQ 单机部署 | broker 故障影响扇出 / 点赞落库 | 降级回 DB 同步链路；后续可换集群地址 |
| CORS 未收敛 | 安全基线不足（S-2） | 线上 nginx 同源，待域名清单（prd.md Q-5） |
| 上传未做 Magic Number 校验 | 伪装文件风险（S-1） | 扩展名白名单 + 20MB 上限，待补（prd.md Q-6） |
| 入口为 IP + 端口、无 HTTPS | 传输未加密 | 上线前待域名 / 证书（docs/部署文档.md §0） |
| `api.yaml` 迁移未完成 | 契约双轨过渡期存在漂移风险 | 已迁移认证管理（11 个）+ 帖子详情 §5.3（1 个），共 12/62；新变更必须写入 `api.yaml`，其余 50 个存量接口按模块补齐 |
| `docs/接口文档.md` 与实现存在口径差异 | 前端可能误读响应字段 | 已登记于 task_board.md 待确认项，按 QA 流程处理 |
| C-14 热点帖子缓存实现中 | 规格与代码可能不一致 | 以 specs/004 为准，完成后由 QA 对照 `api.yaml` 与 `db_schema.sql` 回归 |
