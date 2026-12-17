# Quickstart: 关注、好友与好友私信 验证指南

**Feature**: `002-follow-friend-chat`

## 前置条件

1. MySQL / Redis 容器运行中（`deploy/` 下 `docker compose ps` 均为 healthy 或本地对应服务已启动）。
2. 已对存量库执行增量 DDL（`specs/002-follow-friend-chat/data-model.md` 中 4 张表的 `CREATE TABLE IF NOT EXISTS`，与 `backend/src/main/resources/db/house_design.sql` 末尾一致）。
3. 后端启动：`cwd=backend`，`mvn spring-boot:run`（或 IDEA 启动）。
4. 前端启动：`cwd=frontend`，`npm run dev`，访问 `http://localhost:5173`。
5. 准备两个测试账号 A、B（均完成登录）。

## 自动化检查

```bash
# 后端（cwd=backend）
mvn clean test

# 前端（cwd=frontend）
npm run build
```

## 端到端冒烟步骤

### 1. 关注与取消关注（US1）

1. A 登录，在「装修小圈」点击 B 发布的帖子作者头像/昵称 → 进入 B 的主页 `/users/{B.id}`。
2. B 的主页显示粉丝数、关注数、帖子列表；A 点击「关注」→ 按钮变「已关注」，B 粉丝数 +1，A 关注数 +1；刷新页面状态保持。
3. A 打开自己的主页（或「我的」→ 我的关注 / 我的粉丝）→ 关注列表包含 B；「我的」页个人信息区展示自己的关注数与粉丝数，且与主页数字一致，点击数字进入对应列表；B 的主页仅展示资料计数与帖子，不展示关注/粉丝页签与列表。
4. A 点击「已关注」并确认取消 → 双方计数还原，列表移除。
5. A 访问自己的主页不显示关注/发私信按钮；直接调用关注自己接口返回 `code=400`。
6. **关注通知（R-5）**：A 关注 B 后，B 的 `GET /api/notifications/summary` 中 `followUnread=1`、导航「消息」出现未读角标；B 打开消息中心「关注通知」Tab（`GET /api/notifications/follows`）看到「A 关注了你」→ `followUnread` 清零、刷新不复现；A 重复关注 B 不增加未读；A 取消关注后该通知不再展示；A 重新关注后重新触发一条未读通知。

### 2. 双向关注自动成为好友（US2）

1. A 关注 B（B 尚未关注 A）：B 的主页对 A 不显示「发私信」。
2. B 登录并关注 A：双方刷新主页/好友列表 → 显示「好友」标识与「发私信」入口；`GET /api/users/me/friends` 双方均包含对方。
3. A 尝试取消关注 B → 好友关系解除，双方好友列表移除对方，「发私信」入口消失；再调用发消息接口返回 `code=400`「仅好友之间可以私信」。
4. 双方重新互关 → 恢复好友状态，历史会话可继续发送。

### 3. 好友私信（US3）

1. A、B 互关后，A 在 B 主页点击「发私信」→ 进入 `/messages/{B.id}`，输入「你好」发送 → 消息即时出现在对话末尾。
2. B 刷新页面（或等待轮询）→ 左侧导航「消息」出现未读角标，`/messages` 会话列表出现与 A 的会话并显示未读数；`GET /api/notifications/summary` 的 `messageUnread` ≥ 1。
3. B 打开与 A 的会话 → 消息按时间正序展示，未读数清零、导航角标减少；B 回复一条 → A 在轮询/刷新后看到回复。
4. 发送空白内容（仅空格）→ 前端拦截/后端返回 400，不产生消息；发送超过 500 字 → 返回 400。
5. 非好友 C 直接调用 `POST /api/conversations/{A.id}/messages` → 返回 `code=400`「仅好友之间可以私信」。
6. 用户 C 直接调用 `GET /api/conversations/{A.id}` 查看 A 与 B 的会话：仅返回 C 与 A 之间的（空）数据，不泄露 A/B 的消息；未登录调用任意接口返回 HTTP 401。

### 4. 关注动态红点（US4）

1. A 关注 B（此时 B 已有一条旧帖）→ A 刷新页面：「小圈」导航**无**红点（关注前旧帖不计入）。
2. B 发布一条新帖 → A 刷新页面（或等待角标轮询）→ 左侧「小圈」导航出现红点；`GET /api/notifications/summary` 的 `feedUnread` ≥ 1。
3. A 进入「小圈」并切换到「关注」Tab → 列表展示 B 的新帖与历史帖；红点消失；刷新页面红点不复现，`feedUnread` 变为 0。
4. B 再发布一条新帖 → A 刷新后红点重新出现。
5. A 取消关注 B → B 再发帖 → A 不再出现红点。
6. B 发布新帖后立即删除该帖 → A 的 `feedUnread` 不增加/恢复为 0，红点不出现。

### 5. 数据库与回归检查

1. `SHOW TABLES` 确认新增 `t_follow`、`t_follow_feed_read`、`t_conversation`、`t_private_message`。
2. 存量社区功能（发帖、列表、详情、点赞、评论/回复、删除）回归正常，接口字段无变化。
3. 既有 `t_user`/`t_post` 等表结构未变化。
