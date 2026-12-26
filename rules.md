# 筑梦家 · 协同开发规范（rules.md）

> SOP 共享文件之一 · 版本 v0.1.0（2026-12-25 生效，随契约 v0.1.0 冻结）
> 适用对象：Orchestrator 与 PM / Architect / Backend / Frontend / QA 全部 Agent。
> 与 `AGENTS.md` 的关系：`AGENTS.md` 记录仓库级约定与多 Agent 协同 SOP（流程、角色、关卡），本文记录编码、接口、分支、测试四类执行规范；两者冲突时以更严格者为准。

---

## 1. 效力与事实源优先级

| 事项 | 唯一事实源 | 说明 |
| --- | --- | --- |
| 产品需求 | `prd.md` | 与 `docs/需求文档.md` 同步维护 |
| 技术方案 | `trd.md` | 与 `docs/部署文档.md`、`docs/数据库设计.md` 设计说明同步 |
| 接口契约 | `api.yaml` | 与 `docs/接口文档.md` 同步；**迁移过渡期见 §4.1** |
| 数据库结构 | `db_schema.sql` | 与 `docs/数据库设计.md`、`backend/src/main/resources/db/*.sql` 同步 |
| 任务状态 | `task_board.md` | 仅 Orchestrator 更新 |
| 执行规范 | `rules.md` | 本文 |

- 任何 Agent 不得依据口头约定、聊天记录或自行推测修改接口；接口路径、请求参数、响应结构、状态码、错误码和权限要求均以 `api.yaml` 为准。
- 只有 Architect Agent 可以提出契约变更，且必须经人工确认后才能标记冻结（流程见 `AGENTS.md`「多 Agent 协同 SOP」）。

---

## 2. 角色边界速查

| 角色 | 可以改 | 禁止 |
| --- | --- | --- |
| PM Agent | `prd.md`、`docs/需求文档.md` | 设计库表、定义接口、写代码、改 `api.yaml` |
| Architect Agent | `trd.md`、`api.yaml`、`db_schema.sql` 及对应 docs | 直接写业务代码 |
| Backend Agent | 任务范围内的 `backend/` 文件、对应单测 | 改前端、改契约、跨层直连 Mapper |
| Frontend Agent | 任务范围内的 `frontend/` 文件 | 改后端、改契约、硬编码兼容契约差异 |
| QA Agent | 只读代码与文档，输出问题清单与报告 | 直接改业务代码、降低验收标准 |
| Orchestrator | `task_board.md`、调度与核验 | 编写业务代码、私自修改接口契约、绕过人工关卡 |

---

## 3. 编码规范

### 3.1 后端（Spring Boot 3.2.5 / JDK 17 / MyBatis-Plus）

- 分层：`controller` 只收参 / 调服务 / 包 `Result`；业务逻辑在 `Service` + `impl`；`dto/request|response` 不复用实体；`mapper` 用 MyBatis-Plus；`common` 放横切能力；`Utils` 为 `final` 静态工具。
- 入参一律 DTO + `@Valid`（`@NotBlank` / `@Size` / `@Pattern` 等），校验消息为可直接展示的中文。
- 业务失败抛 `BusinessException(code, message)`，由全局异常处理器统一包装 `Result`；**禁止**用 `null` 或 `Result.error` 表达业务失败。
- 资源归属一律取 `UserContext.getUserId()`；资源不存在与越权统一返回 404，不区分。
- 密码只存 BCrypt；日志禁止出现明文密码、验证码、完整邮箱（邮箱需掩码）。
- 所有密钥 / 密码走环境变量；腾讯云 COS 是唯一文件存储后端，不做本地回退。
- 新代码必须有类 / 方法 / 字段注释，沿用现有命名与分层；不把业务逻辑写进 Controller；Controller 不得注入 Mapper。
- 不恢复已下线的手机号 / 短信登录链路。
- 需要新增依赖时必须先询问用户。

### 3.2 前端（Vue 3.5 / Vite 5 / Element Plus）

- 目录分工：`api/` 接口封装、`views/` 页面、`stores/` Pinia、`router/` 路由、`styles/` 设计令牌；图片直接用 COS 公网 URL。
- 禁止页面内硬编码颜色 / 圆角 / 阴影，统一使用 `styles/tokens.scss` 设计令牌。
- 面向用户的文案不暴露技术细节（堆栈、字段名、内部错误码）。
- 契约未完成时可用明确标注的 Mock 数据开发，但不得把 Mock 结构当作最终接口；后端就绪后必须移除 Mock 并联调。

### 3.3 通用

- 不擅自做大重构、改无关文件。
- 方法体只有两三行且复用次数不超过两次时，禁止抽成独立方法，必须内联。
- 代码注释使用中文。

---

## 4. 接口规范

### 4.1 事实源与迁移过渡

- `api.yaml`（OpenAPI 3.0.3）是前后端唯一契约源。
- 当前迁移进度见 `api.yaml` 头部 `info.description`：已迁移模块以 `api.yaml` 为准；**未迁移的存量接口在迁移完成前暂以 `docs/接口文档.md` 为基线**，新接口与新变更必须直接写入 `api.yaml`。
- 契约字段必须与后端 DTO / Controller 逐字一致（字段名、类型、必填、约束、默认值、枚举值）。

### 4.2 响应与状态码

- 所有接口统一返回 `Result`：`{ code, message, data }`；`code=200` 表示成功，`message` 成功时为 `success`。
- 业务成功与业务失败的 **HTTP 状态码都是 200**，以响应体 `code` 为准；**只有鉴权失败返回 HTTP 401**（拦截器直接写 HTTP 401 + `{"code":401,"message":"...","data":null}`）。
- 业务错误码约定：`400` 参数 / 业务错误，`401` 未登录或凭证无效，`404` 资源不存在或不属于当前用户，`409` 操作冲突，`429` 触发频率限制，`500` 服务器内部错误，`503` 依赖服务暂不可用。
- 失败响应统一为 `{ "code": 错误码, "message": "可直接展示给用户的原因", "data": null }`。

### 4.3 通用约定

- 接口基址：`/api`；编码 UTF-8；JSON 接口 `Content-Type: application/json`。
- 鉴权：除登录、注册、发送验证码、验证码登录四个接口（`/api/auth/login`、`/api/auth/register`、`/api/auth/email/code`、`/api/auth/email/login`）及 swagger / actuator 外，其余接口需 `Authorization: Bearer <token>`；token 有效期 7 天。
- 分页参数：`pageNum`（从 1 开始，默认 1）、`pageSize`（默认 20，最大 50，越界自动收敛）；分页响应 `{ total, records }`。游标分页接口单独在 `api.yaml` 定义。
- 时间字段：字符串，格式 `yyyy-MM-dd'T'HH:mm:ss`（如 `2026-10-14T10:00:00`）。
- 文件上传：`multipart/form-data`；图片仅接受 jpg / jpeg / png / gif / webp，知识库文档仅接受 pdf / doc / docx / md / markdown / txt / html / htm，单文件均不超过 20MB。
- 业务接口中的图片一律传已通过上传接口获得的本系统 URL（COS 公网绝对 URL）。

### 4.4 文档同步（硬性）

- 新增或变更接口、字段、Redis key、表结构、MQ 主题，必须同步：`api.yaml`、`docs/接口文档.md`、`docs/数据库设计.md`、`docs/部署文档.md`（涉及配置 / 环境变量时）、`docs/TODO.md`、`task_board.md`。
- `docs/接口文档.md` 固定三段式：基本信息 → 请求参数 → 响应数据；字段与 DTO / Controller 逐字一致，附请求 / 响应样例；业务错误写「HTTP 200 + body.code 非 200」，仅鉴权失败写 401。

---

## 5. 数据库与缓存规范

- 全部逻辑外键，不建数据库级外键约束；归属与级联由应用层事务保证。
- 建表用 `CREATE TABLE IF NOT EXISTS`；结构变更须同步 `db_schema.sql`、`docs/数据库设计.md` 与 `backend/src/main/resources/db/*.sql`，并升 `db_schema.sql` 版本号。
- 冗余计数器（`t_post.like_count` / `comment_count`、`t_conversation.*_unread`）必须在写入路径同步或以对账任务修正，最终事实以明细表为准。
- 新增 Redis key 必须在 `docs/数据库设计.md`「Redis 键设计」登记：Key 命名、类型、Value、TTL、读 / 写时机、对应需求编号。
- 新增 RocketMQ 主题必须在 `trd.md` 与 `docs/数据库设计.md` 登记：主题名、消息类型（普通 / 顺序 / 延迟 / 广播）、消息体、消费组、重试与幂等策略。
- 敏感数据（密码、验证码、完整邮箱、密钥）不得写入日志、不得落库明文。

---

## 6. 分支与提交规范

- 当前主干为 `main`；未经授权不 `git push`、不改写历史、不 force push。
- 提交信息用中文动词短语，单次提交只做一件事（如「实现热点帖子缓存本地层」「同步 C-14 接口文档」）。
- 只提交与任务相关的文件；提交前自查无密钥、无构建产物、无调试残留。
- 禁止提交：`.env`、`target/`、`node_modules/`、`dist/`、`deploy/backups/`、`.trae/`、`docs/kb-corpus/` 等，以 `.gitignore` 为准。
- 涉及契约冻结版本的提交，须在提交信息或 `task_board.md` 中记录契约版本号。

---

## 7. 测试要求

### 7.1 命令

| 范围 | 命令 | 目录 |
| --- | --- | --- |
| 后端测试 | `mvn clean test` | `backend` |
| 后端打包 | `mvn clean package -DskipTests` | `backend` |
| 前端构建 | `npm run build` | `frontend` |
| 部署 | `docker compose up -d --build` | `deploy` |

- `mvn` 不在 PATH 时用 `D:\develop\apache-maven-3.9.4\bin\mvn.cmd`。
- 报 `NoClassDefFoundError` 时先 `mvn clean compile` 排除 IDE 脏 class。

### 7.2 门槛

- 后端改动：`mvn clean test` 必须通过；新增 / 修改的业务逻辑必须有对应单元测试。
- 前端改动：`npm run build` 必须通过；涉及交互的改动须有浏览器冒烟证据（页面、操作、结果）。
- 每个任务完成后，执行者按「输出五要素」回报：修改文件范围、实现摘要、执行的检查 / 测试命令及结果、未解决问题与风险、需其他 Agent 或人工确认的事项。
- QA 回归必须核对：接口契约一致性、参数校验、异常处理、权限控制、状态流转、并发安全、测试覆盖、前端交互。
- 涉及支付、库存、预约名额、状态流转、资金或权限校验等高风险逻辑时，必须标记为需要人工复核。

---

## 8. 契约变更流程（摘要）

1. 提出变更：原因、影响范围、业务优先级。
2. PM Agent 更新 `prd.md` 并重新确认验收标准。
3. Architect Agent 更新 `trd.md`、`api.yaml`、`db_schema.sql` 及版本号。
4. 人工评审并批准新契约。
5. Orchestrator 通知受影响的 Backend / Frontend Agent。
6. 前后端分别适配新契约。
7. QA Agent 执行回归测试。

禁止 Backend / Frontend Agent 私自修改 `api.yaml`，也禁止通过本地 Mock、硬编码字段或兼容层绕过契约变更流程。
