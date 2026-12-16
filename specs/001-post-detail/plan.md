# Implementation Plan: 帖子详情页（C-12）

**Branch**: `001-post-detail` | **Date**: 2026-12-16 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-post-detail/spec.md`

## Summary

补齐"单帖查询"缺口并落地详情页：后端新增 `GET /api/posts/{id}`，复用现有 `PostResponse` 与 `toResponse`
装配逻辑，按当前登录用户回填 `likedByMe`；前端新增 `/posts/:id` 二级页 `PostDetail.vue`，
复用既有评论/回复/点赞/删除接口完成互动。评论展示逻辑从 `Community.vue` 抽为公共组件，
避免两处维护同一套 200 行交互代码。本次不改表结构，不引入新依赖。

## Technical Context

**Language/Version**: JDK 17（Spring Boot 3.2.5）+ JavaScript（Vue 3.5 / Vite 5）

**Primary Dependencies**: Spring Web / MyBatis-Plus / Jakarta Validation / Lombok；Vue Router 4 / Pinia / Element Plus / Axios

**Storage**: MySQL 8（`t_post`、`t_comment`、`t_post_like`、`t_comment_like`，**无变更**）；Redis 与 COS 不涉及

**Testing**: 后端 `mvn clean test`；前端 `npm run build`；人工冒烟见本文 §验证步骤

**Target Platform**: Web（Chrome/Edge/Safari 近两版本），部署于 Docker Compose 单机

**Project Type**: Web application（`backend/` + `frontend/` 全栈单体）

**Performance Goals**: 单帖查询接口 P95 < 200ms；详情页首屏 < 1s（SC-002）；单次请求 SQL 条数 ≤ 3（不含评论列表）

**Constraints**: 不新增数据库表/字段；不引入新第三方依赖；不改动列表接口既有契约；评论列表沿用现有"一次全量返回"

**Scale/Scope**: 新增 1 个后端接口、1 个前端页面、1 个公共组件、1 条路由、1 处文档章节；涉及文件 ≤ 10 个

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原则 | 门禁要求 | 本方案落实 | 结论 |
| --- | --- | --- | --- |
| I. 文档先行，契约单一事实源 | 先改 `docs/` 再写代码，接口三段式与 DTO 逐字一致 | T001 先补 `docs/接口文档.md` §5.3 帖子详情（三段式 + 样例），再改 `docs/需求文档.md` C-12 状态与 `TODO.md` | PASS |
| II. 分层与职责单一 | Controller 收参/调 Service/包 Result；DTO 不复用实体 | `PostController.getPostDetail` 仅收 `@PathVariable` + 调 Service；新增方法落在 `PostService`/`PostServiceImpl`；复用 `PostResponse`，不暴露 `Post` 实体 | PASS |
| III. 安全与隐私默认从严 | 归属取 `UserContext`；不存在与越权统一 404；禁止 null 表达失败 | 接口需登录（既有拦截器）；`postMapper.selectById` 为空抛 `BusinessException(404, ...)`；`likedByMe` 由 `UserContext.getUserId()` 查询；日志只记 `postId/userId` | PASS |
| IV. 可验证的交付门禁 | 后端测试 + 前端构建通过 | T012 执行 `mvn clean test`；T013 执行 `npm run build`；均需在交付说明给出结果 | PASS |
| V. 克制演进 | 最小改动、不加依赖、不无关重构 | 仅新增接口与页面；唯一重构是把评论块抽为组件（见 §关键取舍），不新增依赖，不动其他模块 | PASS |

**Post-Phase-1 复核**：设计未引入新表、新依赖、新越权路径，五条原则仍全部 PASS，无 Complexity Tracking 条目。

## 关键取舍

| 取舍点 | 选择 | 为什么 | 被否方案 |
| --- | --- | --- | --- |
| 评论交互复用方式 | 从 `Community.vue` 抽出 `PostComments.vue` 公共组件，列表页与详情页共同引用 | 评论区含点赞乐观更新、回复归并、裂图隐藏、删除回滚等约 200 行逻辑；复制一份必然产生双份 bug | ①详情页复制一份评论逻辑：违背单一事实源，后续修 bug 要改两处；②详情页内嵌 iframe/子路由复用整页：路由与布局错乱，收益为负 |
| 详情接口返回结构 | 直接复用 `PostResponse`，`comments` 保持 `null` | 与列表元素结构一致，前端可复用同一渲染逻辑与类型判断；评论另有独立接口 | 新建 `PostDetailResponse` 内嵌评论：与评论接口重复返回、字段两处漂移，且评论全量嵌套会让单帖响应不可控 |
| 详情接口鉴权口径 | 登录即可读，不做作者归属限制 | 社区帖子对全体登录用户可见（spec Assumptions）；越权限制只作用于删除/编辑类写操作 | 仅作者可看：与社区"公开分享"定位冲突，且会让他人点赞/评论无处落地 |
| 列表到详情的跳转方式 | 列表卡片正文/图片区可点击，作者与按钮区域阻止冒泡 | 避免"点赞/删除/展开评论"误触发跳转，交互可预期 | 整卡点击：点赞、删除按钮必被误触 |
| 评论数据加载时机 | 进入详情页即加载帖子 + 评论两条请求并行 | 详情页评论区是主要内容，无需折叠展开；并行可压低首屏时间 | 懒加载/分页：本期评论不分页，懒加载会制造"看不到评论"的错觉 |

## Project Structure

### Documentation (this feature)

```text
specs/001-post-detail/
├── spec.md              # 需求规格（已产出）
├── plan.md              # 本文件
├── tasks.md             # 任务拆解（/speckit-tasks 产出）
└── checklists/
    └── requirements.md  # 需求质量清单（已产出）
```

### Source Code (repository root)

```text
backend/src/main/java/com/housedesign/
├── controller/PostController.java          # 新增 GET /api/posts/{id}
├── Service/PostService.java                # 新增 getPostDetail(Long id)
└── Service/impl/PostServiceImpl.java       # 实现：存在性校验 + likedByMe 回填，复用 toResponse

frontend/src/
├── api/post.js                             # 新增 getPost(id)
├── router/index.js                         # 新增 /posts/:id → PostDetail
├── views/PostDetail.vue                    # 新增详情页
├── views/Community.vue                     # 卡片跳转 + 评论块改为引用公共组件
└── components/PostComments.vue             # 新增：帖子评论区（评论/回复/点赞/删除/裂图隐藏）

docs/
├── 接口文档.md                              # 新增 §5.3 帖子详情（原 5.3 起顺延），目录同步
├── 需求文档.md                              # C-12 状态与说明更新
└── TODO.md                                 # 勾掉 C-12，登记后续（评论分页等）
```

**Structure Decision**: 沿用既有 web application 两层结构。后端接口按 `Controller → Service → Mapper` 落位，
不新增 DTO（复用 `PostResponse`）；前端按 `api → views → components` 落位，路由沿用 `router/index.js` 静态注册，
详情页与 `ProjectDetail.vue` 同为二级页（显示顶部导航，`meta` 不设 `hideTab`）。

## 接口设计（Phase 1 契约摘要）

| 项 | 内容 |
| --- | --- |
| 路径 / 方法 | `GET /api/posts/{id}` |
| 鉴权 | 需要（未登录由既有 `JwtInterceptor` 返回 401） |
| 路径参数 | `id`：number，必须，帖子 ID |
| 成功响应 | `Result<PostResponse>`，`data` 同列表元素结构（`comments` 为 `null`） |
| 失败响应 | 不存在：HTTP 200 + `code=404`，`message="抱歉，帖子不存在了~"`；未登录：HTTP 401 |
| 关键字段 | `id`、`userId`、`authorName`、`authorAvatar`、`content`、`images`、`likeCount`、`commentCount`、`likedByMe`、`createdAt` |

数据读取路径：`t_post` 主键查询 → `t_user` 补作者 → `t_post_like` 统计当前用户是否已赞（`likeCount` 直接取帖子冗余计数，不再 COUNT）。

## 验证步骤（人工冒烟）

1. 登录后进入「装修小圈」，点击任意帖子卡片 → 进入 `/posts/{id}`，正文/图片/计数与列表一致。
2. 刷新详情页 → 内容保持，无白屏。
3. 在详情页点赞（计数 +1、刷新保持）→ 取消点赞（计数 -1）。
4. 发表评论 → 新评论即时出现且评论数 +1；对他人评论回复 → 显示"回复 某人"。
5. 删除自己的一条评论 → 该条消失、评论数按实际删除数回减。
6. 作者删除帖子 → 回到列表且该帖消失；他人进入同一帖子地址 → 提示"帖子不存在或已删除"。
7. 数据库确认：`t_post`、`t_comment`、`t_post_like`、`t_comment_like` 表结构未变化。

## Complexity Tracking

> 无违例，本节留空。
