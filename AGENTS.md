# AGENTS.md

面向 AI Agent 的仓库级约定。人类文档见 `README.md` 与 `docs/`；接口、库表、部署细节以根目录 SOP 六件套（见「多 Agent 协同 SOP」）和代码为准，本文不重复。

## 项目
- 全栈单体：`backend/`（Spring Boot 3.2.5 / JDK 17 / MyBatis-Plus）、`frontend/`（Vue 3.5 / Vite 5 / Element Plus）、`deploy/`（Docker Compose）。
- 数据：MySQL 8（业务）、Redis 7（限流/验证码/锁）、PostgreSQL 16 + pgvector（RAG 向量）、腾讯云 COS（唯一文件存储）。
- AI：阿里云百炼，Key 走 `BAILIAN_API_KEY`；线上地址 `http://101.201.226.45`。

## 命令（优先使用，勿猜）

后端，`cwd=backend`：
- 启动：`mvn spring-boot:run`
- 测试：`mvn clean test`
- 打包：`mvn clean package -DskipTests`
- 报 `NoClassDefFoundError` 时先 `mvn clean compile`，排除 IDE 脏 class。
- `mvn` 不在 PATH 时用 `D:\develop\apache-maven-3.9.4\bin\mvn.cmd`。

前端，`cwd=frontend`：`npm install` → `npm run dev`（:5173，代理 /api）→ `npm run build`。

部署，`cwd=deploy`：`docker compose up -d --build`；看日志 `docker compose logs -f backend`。改 `.env` 或镜像内容后必须带 `--build`。

## 结构与分层
- 后端：`controller` 只收参/调服务/包 `Result`；业务在 `Service`+`impl`；`dto/request|response` 不复用实体；`mapper` 用 MyBatis-Plus；`common` 放横切能力；`Utils` 为 `final` 静态工具。
- 前端：`api/` 接口封装、`views/` 页面、`stores/` Pinia、`router/` 路由、`styles/` 设计令牌；图片直接用 COS 公网 URL。
- 根目录 SOP 六件套（`prd.md` / `trd.md` / `api.yaml` / `db_schema.sql` / `task_board.md` / `rules.md`）是多 Agent 协同事实源；`docs/` 是人类文档，需求、接口、数据库、部署、TODO 与六件套同步维护。

## 必须遵守
- 改动前先读相关代码与 `docs/`，先更新文档口径再写代码；改动后同步文档。
- 入参用 DTO + `@Valid`；业务失败抛 `BusinessException`，统一 `Result`；禁止用 `null`/`Result.error` 表示业务失败。
- 资源归属一律取 `UserContext.getUserId()`；不存在与越权统一 404。
- 密码只存 BCrypt；日志禁止出现明文密码、验证码、完整邮箱（邮箱掩码）。
- 所有密钥/密码走环境变量；COS 是唯一存储后端，不做本地回退。
- 新代码必须有类/方法/字段注释，并沿用现有命名与分层。
- 提交前保证 `mvn clean test` 与（前端改动时）`npm run build` 通过，并说明验证结果。
- 需要新增依赖时必须先询问用户

## 边界（禁止）
- 禁止提交 `.env`、`target/`、`node_modules/`、`dist/`、`deploy/backups/`、`.trae/`、`docs/kb-corpus/`；以 `.gitignore` 为准。
- 未经授权不 `git push`、不改写历史、不 force push。
- 不擅自做大重构、改无关文件。
- 不恢复已下线的手机号/短信登录链路。
- 不在代码库硬编码任何密钥、账号、内网地址。
- 不把业务逻辑写进 Controller，不跨层直连 Mapper（Controller 不得注入 Mapper）。

## 高频坑
| 现象 | 处理 |
| --- | --- |
| 时间差 8 小时 | 容器显式 `TZ=Asia/Shanghai` |
| 生成任务先超时后成功 | 长任务刷新 `updated_at`，对账前查 Redis 占位 |
| 对象存储签名 URL curl 200、程序 403 | WebClient 用 `URI.create(url)` 重载 |
| 备份恢复 `No database selected` | `mysqldump` 必须带 `--databases` |
| PowerShell 5 命令串联失败 | 用 `;` 不用 `&&`；SQL 经文件/stdin 传入 |

## 文档
- `docs/接口文档.md` 固定三段式：基本信息 → 请求参数 → 响应数据；字段与 DTO/Controller 逐字一致，附请求/响应样例。
- 业务错误写“HTTP 200 + body.code 非 200”，仅鉴权失败写 401。
- 新增接口、字段、Redis key、表结构必须同步 `api.yaml`、`db_schema.sql`、`task_board.md`、接口文档、数据库设计、部署文档（涉及）与 TODO。

## 多 Agent 协同 SOP（2026-12-25 启用）

共享文件（仓库根目录，协同唯一事实源）：

| 文件 | 内容 | 维护角色 | 对应人类文档 |
| --- | --- | --- | --- |
| `prd.md` | 已确认的产品需求（含异常场景、待确认问题、锁定记录） | PM | `docs/需求文档.md` |
| `trd.md` | 技术方案（架构、权限、事务并发、缓存、MQ、异常、部署、风险） | Architect | `docs/部署文档.md`、`docs/数据库设计.md` 设计说明 |
| `api.yaml` | OpenAPI 3.0.3 接口契约，前后端唯一事实源 | Architect | `docs/接口文档.md` |
| `db_schema.sql` | 数据库结构快照（MySQL + PostgreSQL） | Architect | `docs/数据库设计.md`、`backend/src/main/resources/db/*.sql` |
| `task_board.md` | 任务状态、负责人、依赖、阻塞与验证证据 | Orchestrator | `docs/TODO.md` |
| `rules.md` | 编码、接口、分支、测试规范 | Orchestrator | 本文 |

- 过渡期：`api.yaml` 目前仅迁移认证模块（11 个接口），未迁移的存量接口暂以 `docs/接口文档.md` 为基线；新接口与新变更必须直接写入 `api.yaml`。
- 任何 Agent 不得依据口头约定、聊天记录或自行推测修改接口；接口路径、参数、响应、状态码、错误码、权限以 `api.yaml` 为准。

角色与权限：
- Orchestrator（主 Agent）：调度、核验实际文件与测试结果、维护 `task_board.md`；不写业务代码、不私自改契约、不绕过人工关卡。
- PM：只维护 `prd.md`；不设计表、不定义接口、不写代码。需求不明确时列出待人工确认问题（`prd.md` §12），不得擅自补全关键业务规则。
- Architect：基于已锁定 PRD 输出 / 维护 `trd.md`、`api.yaml`、`db_schema.sql`；只有 Architect 可提出契约变更，须记录版本号、原因、影响范围与兼容方案，未经人工确认不得标记冻结。
- Backend：按冻结契约实现后端与单测，只改任务范围内文件；支付、名额、状态流转、资金、权限校验等高风险逻辑标记人工复核。
- Frontend：按冻结契约实现类型、请求层、页面与校验；Mock 须明确标注且后端就绪后移除；契约不满足页面需求时提契约变更申请。
- QA：对照 PRD、TRD、契约、库表与代码做一致性检查，输出问题清单（位置、级别、复现、期望、实际、责任角色）并回归；不改业务代码、不降低验收标准。

阶段与人工关卡（未通过不得进入下一阶段）：
1. 需求收敛：PM 产出 `prd.md` → 人工评审通过后标记锁定（记录版本与日期）。
2. 架构设计与契约冻结：Architect 产出 `trd.md`、`api.yaml`、`db_schema.sql` → Orchestrator 检查完整性 → 人工评审通过后标记 `frozen` 并记录契约版本。
3. 并行开发：契约冻结后同时派发 Backend / Frontend；任务状态 `pending / running / blocked / completed / failed` 记录于 `task_board.md`。
4. 并行汇合：前后端均完成才进入 QA；仅一方完成只做该侧独立检查，不得标记整体完成。
5. QA 校验与修复循环：契约不一致 → 退回对应端修复；契约正确但业务 / 架构问题 → 退回 Architect；契约缺陷 → 走变更流程；同一问题达重试上限或高风险 → 停止自动循环，升级人工。
6. 交付归档：汇总变更、测试结果、QA 报告与遗留风险，核对六件套与 `docs/` 一致，更新 `task_board.md`，提交人工最终验收。

契约变更流程（冻结后）：提交原因 / 影响 / 优先级 → PM 更新 `prd.md` 与验收标准 → Architect 更新 `trd.md`、`api.yaml`、`db_schema.sql` 与版本号 → 人工评审批准 → Orchestrator 通知前后端适配 → QA 回归。禁止前后端私改 `api.yaml`，禁止用 Mock、硬编码字段或兼容层绕过。

异常升级人工：PRD 关键歧义、架构缺异常 / 并发处理、接口与契约不一致、并行任务超时或失败超重试上限、同一问题反复修复失败、安全 / 资金 / 权限 / 数据一致性风险、需求变化。

完成回报（每个 Agent 必须返回）：① 修改文件范围 ② 实现摘要 ③ 已执行检查 / 测试命令及结果 ④ 未解决问题与风险 ⑤ 需其他 Agent 或人工确认的事项。Orchestrator 不得只凭“完成声明”判定成功。

## Git
- 提交信息用中文动词短语，单次提交只做一件事。
- 只提交与任务相关的文件；提交前自查无密钥、无构建产物、无调试残留。
