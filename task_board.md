# 筑梦家 · 任务看板（task_board.md）

> SOP 共享文件之一 · 版本 v0.1.1（2026-12-26 更新，随契约 v0.2.0）
> 维护角色：仅 Orchestrator 更新；其他 Agent 只读，回报结果由 Orchestrator 登记。
> 关联：`prd.md`、`trd.md`、`api.yaml`、`db_schema.sql`、`rules.md`、`AGENTS.md`「多 Agent 协同 SOP」。

## 1. 字段与状态约定

| 字段 | 说明 |
| --- | --- |
| 任务 ID | `TB-XXXX`，按创建顺序递增 |
| 角色 | PM / Architect / Backend / Frontend / QA / 人工 |
| 状态 | `pending` 等待依赖 · `running` 执行中 · `blocked` 阻塞 · `completed` 开发完成并通过自检 · `failed` 失败或自检未通过 |
| 依赖 | 前置任务 ID，未满足时不得进入 `running` |
| 阻塞 / 说明 | 阻塞原因、重试次数、升级人工记录 |
| 产出与验证证据 | 修改文件、执行的检查 / 测试命令与结果（不得只写「已完成」） |

规则：前后端均 `completed` 才可进入 QA；同一问题连续重试达上限或涉及高风险（安全 / 资金 / 权限 / 数据一致性）时置 `blocked` 并升级人工。

## 2. 任务列表

| 任务 ID | 标题 | 角色 | 状态 | 依赖 | 阻塞 / 说明 | 产出与验证证据 | 更新时间 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| TB-0001 | 固化多 Agent 协同 SOP：新建共享六件套并写入 AGENTS.md | Orchestrator | completed | — | 仅文档治理变更，不涉及业务代码 | 新增 `prd.md`、`trd.md`、`api.yaml`、`db_schema.sql`、`rules.md`、`task_board.md`；`AGENTS.md` 增加「多 Agent 协同 SOP」章节并更新事实源口径。验证：`api.yaml` PyYAML 解析通过；认证模块 11 接口逐字段对照 Controller / DTO；`db_schema.sql` 对照两份源脚本（17 + 1 表）核对 | 2026-12-25 |
| TB-0002 | PRD v1.0 人工评审与锁定 | 人工 / PM | completed | — | 人工确认（2026-12-25）：Q-1 ~ Q-9 本期暂不纳入，维持现状 | `prd.md` 升 v1.0 并标记已锁定，§12 记录确认结论、§13 追加锁定记录；`docs/需求文档.md` 同步 | 2026-12-25 |
| TB-0003 | TRD / api.yaml / db_schema.sql 人工评审与契约冻结 | 人工 / Architect | completed | TB-0002 | 人工确认（2026-12-25）：接受过渡条款（未迁移接口暂以 `docs/接口文档.md` 为基线，新增 / 变更必须写入 `api.yaml`） | `api.yaml` v0.1.0 `x-contract-status.frozen=true`、`frozenAt=2026-12-25`；`db_schema.sql` v0.1.0；`trd.md` v0.1.0；`rules.md` v0.1.0。验证：PyYAML 解析通过（version 0.1.0，frozen true） | 2026-12-25 |
| TB-0004 | 接口文档 §1.9 / §1.11 响应说明与实现不一致 | Architect / QA | completed | TB-0003 | 人工决策（2026-12-25）：修订文档（不改代码） | `docs/接口文档.md` §1.9.3 / §1.11.3 改为「data 为提示文案、message 为 success」，与 `PersonalController` 实现及 `api.yaml` 一致 | 2026-12-25 |
| TB-0005 | C-14 补登记与阶段判定（走 SOP） | Orchestrator | completed | TB-0002、TB-0003 | 存量在研迭代补登记 | C-14 需求已随 PRD v1.0 锁定（`prd.md` §3.5、N-11、§6.6）；无新表（`db_schema.sql` 不变）；无前端改动；契约基线 `docs/接口文档.md` §5.3 已含缓存说明、ID ≤ 0 → 404 与过载 503 样例（Phase 1 T001–T004 完成）；当前实现范围 = Phase 3–4（US1 / US2），Phase 5–7 未开始（`specs/004-post-cache-hotspot/tasks.md` T020–T032 未勾选） | 2026-12-25 |
| TB-0006 | C-14 Backend Phase 3–4：详情缓存加速、写后失效、防穿透 | Backend | completed | TB-0005 | 工作区改动尚未提交；后端代码由用户手写，助手审查 | 文件：`PostCacheServiceImpl`、`PostCacheEvictConsumer`、`PostBloomInitJob`、`PostBloomFilter`、`PostServiceImpl`（`getPostDetail` 接入缓存、写路径提交后失效、发帖写布隆）、`PostMapper#selectIdsAfter`、`FeedDeliveryModeTest` 适配、`PostBloomFilterTest`、`PostBaseCacheSerializationTest`。验证：`mvn clean test`（backend）52 用例 0 失败，BUILD SUCCESS（2026-12-25） | 2026-12-25 |
| TB-0007 | C-14 Backend Phase 5–6：防击穿 / 热点识别、防雪崩 / 降级（T020–T028） | Backend | pending | TB-0006 | 待启动；后端代码由用户手写（助手给思路与片段并审查）；须落实 QA 发现 F-2、F-3、F-5 | — | 2026-12-25 |
| TB-0008 | C-14 Backend Phase 7：可观测统计、quickstart 冒烟、文档回写（T029–T032） | Backend / QA | pending | TB-0007 | 待启动；冒烟需真实 Redis / RocketMQ 环境 | — | 2026-12-25 |
| TB-0009 | C-14 QA 一致性检查（Phase 3–4 范围） | QA | completed | TB-0006 | 发现 5 条（F-1 ~ F-5），见 §3；无高风险阻断项 | 对照 `specs/004-post-cache-hotspot/spec.md`、`contracts/post-cache-api.md`、`tasks.md` 与工作区代码逐项核对；`mvn clean test` 复跑通过 | 2026-12-25 |
| TB-0010 | 契约变更：将 `GET /api/posts/{id}`（含 C-14 503 降级分支）写入 `api.yaml` | Architect | completed | TB-0003 | 人工指示（2026-12-26）：仅修正文档相关问题；按契约变更流程升版本 | `api.yaml` 升 v0.2.0（`frozen=true`、`frozenAt=2026-12-26`，`changeLog` 记录 0.1.0 / 0.2.0）：新增 path `GET /api/posts/{id}`、schema `ResultPost` / `PostResponse`、tag「装修小圈」，`migratedModules` 增加帖子详情，`pendingModules` 更新为 50 个；逐字段对照 `PostController#getPostDetail`、`PostResponse`、`PostServiceImpl#getPostDetail` 与 `docs/接口文档.md` §5.3。验证：PyYAML 解析通过（version 0.2.0，paths 11，ops 12，schemas 17） | 2026-12-26 |

## 3. QA 问题清单（C-14 Phase 3–4 范围，TB-0009 产出）

| 编号 | 级别 | 位置 | 问题（实际） | 期望 | 责任角色 | 处置 / 状态 |
| --- | --- | --- | --- | --- | --- | --- |
| F-1 | 中 | `api.yaml` | `GET /api/posts/{id}` 未迁移，C-14 新增的 503 降级分支仅记录在 `docs/接口文档.md` §5.3 | 过渡条款要求「新变更必须直接写入 `api.yaml`」 | Architect | 已修复（2026-12-26）：`api.yaml` v0.2.0 迁移该接口并登记 `changeLog`（TB-0010 completed） |
| F-2 | 低 | `PostCacheServiceImpl#getBasePost` | Redis 读写异常未捕获降级，Redis 故障时异常冒泡为 500 | Redis 异常走熔断 / 降级链路（US4 / T025） | Backend | 归入 TB-0007（T025）修复 |
| F-3 | 低 | `PostCacheServiceImpl#getBasePost` | `recordHotRead` 仅在回源 DB 成功时调用，REDIS / LOCAL 命中未计热度 | 读成功即计热度（+1），避免热点识别低估（PRD §6.6、FR-007） | Backend | 归入 TB-0007（T022 / T023）修复 |
| F-4 | 低 | `docs/TODO.md`、`prd.md`、`docs/需求文档.md` | Phase 3–4 实现后文档状态仍为「待实现」、Phase 3/4 未勾选 | 文档状态与实现同步 | Orchestrator | 已同步：`docs/TODO.md` 勾选 Phase 3/4，`prd.md` 与 `docs/需求文档.md` C-14 状态改为「实现中（Phase 3–4 完成，Phase 5–7 待实现）」 |
| F-5 | 低 | `deploy/docker-compose.yml` | backend 服务未透传 `POST_CACHE_*` 环境变量（仅 8 项在 `application-prod.yml` 有默认值，其余无法在容器内覆盖） | 按 T028 核对并透传关键变量 | Backend | 归入 TB-0007（T028）修复 |

## 4. 备注

- **工作区提交范围**：C-14 Phase 3–4 相关代码与文档改动均未提交；`deploy/docker-compose.yml` 中 RocketMQ `HEAP_OPTS` 内存调整与 C-14 任务清单无直接对应，属部署优化，提交时建议与 C-14 分开或经人工确认。
- **C-14 验证边界**：`mvn clean test` 覆盖布隆哈希 / fail-open、缓存序列化等纯逻辑单测；quickstart 冒烟（真实 Redis / RocketMQ、500 并发、停机降级）需在 TB-0008 执行，当前尚未验证。
- **前端**：C-14 不改变请求参数与响应结构，无前端任务。
- **2026-12-26 人工指示**：仅修正文档相关问题（F-1、F-4）；F-2、F-3、F-5 属代码 / 配置类问题，保留在 TB-0007，本次未改动。

## 5. 变更记录

| 日期 | 变更 | 操作人 |
| --- | --- | --- |
| 2026-12-25 | 初始化看板：登记 TB-0001 ~ TB-0004 与存量在研备注 | Orchestrator |
| 2026-12-25 | 落实人工决策：TB-0002 / TB-0003 / TB-0004 完成；补登记 C-14（TB-0005 ~ TB-0010）与 QA 问题清单 F-1 ~ F-5；看板升 v0.1.0 | Orchestrator |
| 2026-12-26 | 仅修正文档问题：TB-0010 完成（`api.yaml` v0.2.0 迁移 `GET /api/posts/{id}`，F-1 关闭）；同步接口文档、TRD 迁移进度与 C-14 状态口径；看板升 v0.1.1 | Orchestrator |
