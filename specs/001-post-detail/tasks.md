---

description: "Task list for 帖子详情页（C-12）"
---

# Tasks: 帖子详情页（C-12）

**Input**: Design documents from `/specs/001-post-detail/`

**Prerequisites**: [plan.md](./plan.md)（必需）、[spec.md](./spec.md)（用户故事来源）

**Tests**: 本仓库无独立前端测试基线，且规格未要求新增单测；验证以 `mvn clean test`、`npm run build`
与 plan §验证步骤 的人工冒烟为准，不额外创建测试文件。

**Organization**: 任务按用户故事分组，US1 完成即构成可演示 MVP。

**协作约定**: 后端 Java 代码由用户手写，助手只提供思路与 10 行以内片段并负责审查（`AGENTS.md`）；
前端代码与 `docs/` 文档可由助手直接实现。

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 可与其他任务并行（不同文件、无依赖）
- **[Story]**: 归属用户故事（US1/US2/US3）
- 每条任务给出准确文件路径

## Path Conventions

- 后端：`backend/src/main/java/com/housedesign/`
- 前端：`frontend/src/`
- 文档：`docs/`

---

## Phase 1: 文档先行（Setup）

**Purpose**: 按宪法原则 I，先把接口契约与需求状态写进 `docs/`，再动代码。

- [x] T001 [P] 在 `docs/接口文档.md` 「5. 装修小圈」章节新增 **帖子详情** 接口文档：三段式（基本信息 → 请求参数 → 响应数据）+ 请求样例 `/api/posts/42` + 成功/404 响应样例，字段与 `PostResponse` 逐字一致；同步更新文首目录并顺延后续小节编号
- [x] T002 [P] 在 `docs/需求文档.md` 更新 C-12 状态（⬜ → 🚧）与说明，补「单帖详情接口 `GET /api/posts/{id}`」口径；§10.2 与技术方案对齐
- [x] T003 [P] 在 `docs/TODO.md` 登记本特性任务清单与已知遗留（评论列表未分页、`commentList` 作者/点赞逐条查询的 N+1）

**Checkpoint**: 文档契约定稿，可据此实现

---

## Phase 2: Foundational（阻塞性前置）

**Purpose**: 详情页依赖的接口与路由骨架，必须先于任何用户故事完成。

- [x] T004 在 `backend/src/main/java/com/housedesign/Service/PostService.java` 新增 `getPostDetail(Long id)` 声明与 Javadoc（含 404 语义），位于 `postList` 之后
- [x] T005 在 `backend/src/main/java/com/housedesign/Service/impl/PostServiceImpl.java` 实现 `getPostDetail`：`postMapper.selectById(id)` 为空抛 `BusinessException(404, "抱歉，帖子不存在了~")` → `userMapper.selectById(post.getUserId())` 补作者 → 新增私有方法 `isPostLiked(Long postId)` 判断当前用户点赞态 → 复用 `toResponse(post, user, likedByMe)`。总 SQL ≤ 3 条，日志只记 `postId`/`userId`
- [x] T006 在 `backend/src/main/java/com/housedesign/controller/PostController.java` 新增 `@GetMapping("/{id}")` 方法 `getPostDetail(@PathVariable Long id)`，返回 `Result<PostResponse>`，方法体只做一行委派并附 Javadoc
- [x] T007 [P] 在 `frontend/src/api/post.js` 新增 `getPost(id)`，路径 `/api/posts/${id}`，与既有注释风格一致
- [x] T008 [P] 在 `frontend/src/router/index.js` 新增 `/posts/:id` → `views/PostDetail.vue`，`name: 'PostDetail'`，注释说明为二级页（显示顶部导航）

**Checkpoint**: `GET /api/posts/{id}` 可用、路由可解析，用户故事可并行开工

---

## Phase 3: User Story 1 - 从社区列表点开帖子详读（P1）🎯 MVP

**Goal**: 点击帖子进入 `/posts/:id`，完整展示作者、时间、正文、图片、点赞数、评论数与本人点赞态；刷新与直链可用。

**Independent Test**: 列表点击进入详情，字段与列表一致；F5 刷新不白屏；访问不存在的 ID 显示"帖子不存在"与返回入口。

- [x] T009 [US1] 新建 `frontend/src/views/PostDetail.vue`：读取 `route.params.id`，`Promise.all` 并行拉取 `getPost` 与 `listComments`；实现 loading / 空 / 404 / 请求失败可重试四种状态；头部展示作者昵称与头像、发布时间、正文、图片栅格、点赞数、评论数
- [x] T010 [US1] `frontend/src/views/PostDetail.vue` 增加图片裂图处理（`brokenImages` 集合 + `@error` 隐藏）与空内容兜底（纯图片帖不渲染空正文块）
- [x] T011 [US1] 在 `frontend/src/views/Community.vue` 让帖子卡片正文/图片区可点击跳转 `/posts/{id}`，点赞、删除、展开评论等按钮加 `@click.stop`，避免误跳转
- [x] T012 [US1] `frontend/src/views/PostDetail.vue` 接入"帖子不存在"分支：`code=404` 时展示提示卡片与「返回装修小圈」按钮，不渲染空白骨架

**Checkpoint**: 详情页可独立演示，构成 MVP

---

## Phase 4: User Story 2 - 详情页点赞与评论互动（P1）

**Goal**: 详情页可点赞帖子、查看全部评论与回复、发表评论/回复、评论点赞，计数即时回显并与列表一致。

**Independent Test**: 详情页完成"点赞 + 发表评论 + 回复他人"三步，页面即时更新；返回列表计数已同步。

- [x] T013 [US2] 新建 `frontend/src/components/PostComments.vue`，把 `Community.vue` 的评论区块（顶层评论/回复分组、评论点赞乐观更新与失败回滚、回复目标切换、评论图片上传、删除评论、裂图隐藏）抽为组件：`props` 仅 `postId`，组件挂载后自行加载评论；`emits` 为 `count-change`（评论数变化量，`+1` 新增、`-n` 删除）
- [x] T014 [US2] 改造 `frontend/src/views/Community.vue`：删除内联评论渲染与处理逻辑（含 `commentsMap`、评论输入与点赞函数），改为引用 `PostComments`；展开评论区只切换 `expandedId`，数据由组件按 `postId` 自行加载
- [x] T015 [US2] `frontend/src/views/PostDetail.vue` 接入 `PostComments`，实现帖子点赞切换的乐观更新（`_liking` 防并发、失败回滚计数、钳制最小 0，与列表页行为一致）
- [x] T016 [US2] `frontend/src/views/PostDetail.vue` 监听子组件 `count-change` 同步更新帖子评论数；提交空内容（无文字且无图片）时组件内拦截并提示"请输入评论内容"

**Checkpoint**: US1 与 US2 均独立可用，详情页互动能力与列表页对齐

---

## Phase 5: User Story 3 - 作者在详情页管理自己的内容（P2）

**Goal**: 作者可在详情页删除自己的帖子与评论；非作者无删除入口。

**Independent Test**: 作者身份删除评论 → 该条与回复消失、评论数回减；他人身份浏览同一帖 → 无任何删除入口。

- [x] T017 [US3] `frontend/src/views/PostDetail.vue` 增加"仅作者可见的删除帖子"入口：`ElMessageBox` 二次确认 → `deletePost` → 成功后 `router.replace('/community')`，失败提示且不跳转
- [x] T018 [US3] `frontend/src/components/PostComments.vue` 保留并校验"仅评论作者可见删除"逻辑，删除成功后向上抛出 `changed`，父级按实际删除条数回减计数（顶层评论含其回复）
- [x] T019 [US3] `frontend/src/views/PostDetail.vue` 校验非作者视图：不渲染删除帖子入口，他人评论不渲染删除按钮（以 `comment.userId === userStore.userInfo?.id` 判断）

**Checkpoint**: 三个用户故事全部独立可用

---

## Phase 6: Polish & 交付验证

**Purpose**: 满足宪法原则 IV 的交付门禁与文档一致性。

- [x] T020 在 `backend` 目录执行 `mvn clean test`，记录结果；报 `NoClassDefFoundError` 时先 `mvn clean compile`
- [x] T021 在 `frontend` 目录执行 `npm run build`，记录结果
- [x] T022 按 plan.md §验证步骤 执行 7 步人工冒烟（含删除回流、刷新保持、404 提示），逐条记录通过/失败
- [x] T023 [P] 回写 `docs/接口文档.md` 响应样例为真实抓包结果，逐字核对字段；`docs/需求文档.md` C-12 状态更新为 ✅ 并在 `docs/TODO.md` 勾选完成
- [ ] T024 自查提交范围：仅含本次相关文件，无 `.env`、`target/`、`node_modules/`、`dist/` 等（以 `.gitignore` 为准）

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 文档**：无依赖，可立即开始（T001–T003 互相独立，可并行）
- **Phase 2 前置**：T005 依赖 T004；T006 依赖 T005；T007、T008 与后端无依赖，可并行
- **Phase 3 US1**：依赖 T006、T007、T008
- **Phase 4 US2**：依赖 US1 页面骨架（T009）；T013 依赖 T007（`listComments` 已在 `post.js`）
- **Phase 5 US3**：依赖 T009、T013
- **Phase 6 验证**：依赖全部实现任务

### Within Each User Story

- 后端：接口声明 → 实现 → Controller
- 前端：`api` 封装 → 页面/组件 → 交互细节（裂图、空态、防误触）
- 文档改口径在前，验证回写在最后

### Parallel Opportunities

- T001 / T002 / T003 三份文档并行
- T007 / T008 与 T004–T006 并行
- T013（抽组件）与 T011（列表跳转）分属不同文件，可并行
- T020 / T021 / T023 可并行执行

---

## Implementation Strategy

### MVP First（仅 US1）

1. Phase 1 文档 → Phase 2 前置
2. Phase 3 完成详情页只读展示与跳转
3. **STOP & VALIDATE**：按 US1 独立测试项验收，可先对内演示

### Incremental Delivery

1. US1 交付只读详情 → 验证
2. US2 交付互动能力（含评论组件抽取）→ 验证列表页无回归
3. US3 交付作者管理 → 验证权限边界
4. Phase 6 门禁与文档收尾

---

## Notes

- [P] 任务 = 不同文件、无前置依赖
- US2 的组件抽取会改动 `Community.vue`，属于必要连带修改，验收时必须回归列表页评论功能
- 每个 Checkpoint 停下验证，避免把问题带到下一个故事
- 提交信息用中文动词短语，单次提交只做一件事
