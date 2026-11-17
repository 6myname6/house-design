# AGENTS.md

面向 AI Agent 的仓库级约定。人类文档见 `README.md` 与 `docs/`；接口、库表、部署细节以 `docs/` 和代码为准，本文不重复。

## 项目
- 全栈单体：`backend/`（Spring Boot 3.2.5 / JDK 17 / MyBatis-Plus）、`frontend/`（Vue 3.5 / Vite 5 / Element Plus）、`deploy/`（Docker Compose）。
- 数据：MySQL 8（业务）、Redis 7（限流/验证码/锁）、PostgreSQL 16 + pgvector（RAG 向量）、阿里云 OSS（唯一文件存储）。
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
- 前端：`api/` 接口封装、`views/` 页面、`stores/` Pinia、`router/` 路由、`styles/` 设计令牌；图片直接用 OSS 公网 URL。
- `docs/` 是契约事实源：需求、接口、数据库、部署、TODO 与代码同改。

## 必须遵守
- 改动前先读相关代码与 `docs/`，先更新文档口径再写代码；改动后同步文档。
- 入参用 DTO + `@Valid`；业务失败抛 `BusinessException`，统一 `Result`；禁止用 `null`/`Result.error` 表示业务失败。
- 资源归属一律取 `UserContext.getUserId()`；不存在与越权统一 404。
- 密码只存 BCrypt；日志禁止出现明文密码、验证码、完整邮箱（邮箱掩码）。
- 所有密钥/密码走环境变量；OSS 是唯一存储后端，不做本地回退。
- 新代码必须有类/方法/字段注释，并沿用现有命名与分层。
- 提交前保证 `mvn clean test` 与（前端改动时）`npm run build` 通过，并说明验证结果。
- 后端由用户手写时，只给思路、10 行以内片段并负责审查；前端功能可直接实现。

## 边界（禁止）
- 禁止提交 `.env`、`target/`、`node_modules/`、`dist/`、`deploy/backups/`、`.trae/`、`docs/kb-corpus/`；以 `.gitignore` 为准。
- 未经授权不 `git push`、不改写历史、不 force push。
- 不擅自新增依赖、做大重构、改无关文件。
- 不恢复已下线的手机号/短信登录链路。
- 不在代码库硬编码任何密钥、账号、内网地址。
- 不把业务逻辑写进 Controller，不跨层直连 Mapper（Controller 不得注入 Mapper）。

## 高频坑
| 现象 | 处理 |
| --- | --- |
| 时间差 8 小时 | 容器显式 `TZ=Asia/Shanghai` |
| 生成任务先超时后成功 | 长任务刷新 `updated_at`，对账前查 Redis 占位 |
| OSS 签名 URL curl 200、程序 403 | WebClient 用 `URI.create(url)` 重载 |
| 备份恢复 `No database selected` | `mysqldump` 必须带 `--databases` |
| PowerShell 5 命令串联失败 | 用 `;` 不用 `&&`；SQL 经文件/stdin 传入 |

## 文档
- `docs/接口文档.md` 固定三段式：基本信息 → 请求参数 → 响应数据；字段与 DTO/Controller 逐字一致，附请求/响应样例。
- 业务错误写“HTTP 200 + body.code 非 200”，仅鉴权失败写 401。
- 新增接口、字段、Redis key、表结构必须同步接口文档、数据库设计、部署文档（涉及）与 TODO。

## Git
- 提交信息用中文动词短语，单次提交只做一件事。
- 只提交与任务相关的文件；提交前自查无密钥、无构建产物、无调试残留。
