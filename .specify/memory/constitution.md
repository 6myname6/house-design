<!--
  Sync Impact Report
  ==================
  Version change: (none) → 1.0.0
  Modified principles: 首次制定
  Added sections: 技术栈与运行约束（II）、开发工作流与质量门禁（III）、Governance
  Removed sections: 无
  Follow-up TODOs:
    - RATIFICATION_DATE 采用本次立宪日期 2026-12-16，如与团队实际决议日不同需修订为 PATCH
-->

# 筑梦家（House-design）Constitution

## Core Principles

### I. 文档先行，契约单一事实源（NON-NEGOTIABLE）

任何新增或修改功能，先盘点现状、更新 `docs/` 中的需求、接口、数据库、部署与 TODO，再写代码；
改动完成后同步回写文档。接口字段必须与 DTO/Controller 逐字一致，数据库字段必须与实体/建表脚本一致。

理由：本项目以 `docs/` 作为多人（含 AI）协作的契约事实源，文档滞后会直接转化为联调返工与线上事故。

### II. 分层与职责单一

Controller 只收参、调 Service、包 `Result`；业务逻辑全部在 `Service` + `impl`；`mapper` 仅做数据访问；
`dto/request|response` 不复用实体；横切能力放 `common`；工具类为 `final` + 静态方法。
Controller 不得注入 Mapper，不得跨层直连数据库。

理由：社区、生成、知识库三条链路共用同一套分层约定，破坏分层会让事务边界与归属校验失效。

### III. 安全与隐私默认从严（NON-NEGOTIABLE）

- 资源归属一律取 `UserContext.getUserId()`，"资源不存在" 与 "越权访问" 统一返回 404，防枚举探测。
- 入参一律 DTO + `@Valid`；业务失败抛 `BusinessException`，禁止用 `null` 或 `Result.error` 表达业务失败。
- 密码只存 BCrypt；日志禁止出现明文密码、验证码、完整邮箱（必须掩码）。
- 所有密钥、账号、内网地址走环境变量，不进代码库；COS 是唯一文件存储后端，不做本地回退。

理由：社区功能直接暴露 UGC 与用户标识，归属校验和脱敏是合规底线，事后补救成本远高于默认从严。

### IV. 可验证的交付门禁

提交前必须通过：后端 `mvn clean test`；涉及前端时 `npm run build`；接口改动需给出真实请求/响应样例。
报 `NoClassDefFoundError` 时先 `mvn clean compile` 排除脏 class。验证结果必须在交付说明中写明。

理由：项目无独立 QA 角色，构建与测试即最终质检；不可验证的改动视为未完成。

### V. 克制演进

只做被要求的改动及其必要连带修改；不擅自新增依赖、不做大重构、不改无关文件、
不恢复已下线的手机号/短信登录链路。方法体两三行且复用不超过两次时禁止抽方法，直接内联。

理由：单体全栈项目耦合面大，最小改动是控制回归风险的主要手段。

## 技术栈与运行约束

- 全栈单体：`backend/`（Spring Boot 3.2.5 / JDK 17 / MyBatis-Plus）、`frontend/`（Vue 3.5 / Vite 5 / Element Plus）、`deploy/`（Docker Compose）。
- 数据：MySQL 8（业务）、Redis 7（限流/验证码/锁/黑名单）、PostgreSQL 16 + pgvector（RAG 向量）、腾讯云 COS（唯一文件存储）。
- 时间统一 `TZ=Asia/Shanghai`；分页参数控制器夹紧 1–50，MyBatis-Plus `maxLimit=50` 双保险。
- 前端遵循设计令牌体系（`styles/tokens.scss` 为单一数据源），页面内禁止硬编码颜色/圆角/阴影。
- 禁止提交 `.env`、`target/`、`node_modules/`、`dist/`、`deploy/backups/`、`.trae/`、`docs/kb-corpus/`。

## 开发工作流与质量门禁

1. 需求变更先在 `docs/需求文档.md` 登记编号与状态，接口变更同步 `docs/接口文档.md` 三段式
   （基本信息 → 请求参数 → 响应数据）。
2. 规格驱动开发使用 `specs/<NNN>-<feature>/`：`spec.md` → `plan.md` → `tasks.md`，任务逐条勾选执行。
3. 后端功能由用户手写时，助手只给思路与 10 行以内片段并负责审查；前端功能与文档可直接实现。
4. 提交信息用中文动词短语，单次提交只做一件事；未经授权不 `git push`、不改写历史、不 force push。

## Governance

## Governance

- 本宪法优先于其他实践文档与个人习惯；与 `AGENTS.md` 冲突时以本宪法为准，并同步修订 `AGENTS.md`。
- 修订须说明动机、影响面与迁移方案；版本按语义化递增：删除或重定义原则为 MAJOR，新增原则/章节为 MINOR，
  措辞澄清为 PATCH。
- 每次 `plan.md` 必须包含 Constitution Check 门禁表；违例必须进入 Complexity Tracking 并说明理由，
  无正当理由的违例不得进入实现阶段。
- 所有评审与交付说明必须核对本宪法条款；合规性由提交者自查、助手复核。

**Version**: 1.0.0 | **Ratified**: 2026-12-16 | **Last Amended**: 2026-12-16
