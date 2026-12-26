-- ============================================================
-- 筑梦家 HouseDesign · 数据库结构（SOP 共享文件 · 契约冻结对象）
-- 版本：v0.1.0（2026-12-25 随契约 v0.1.0 人工评审通过并冻结）
-- 基线：backend/src/main/resources/db/house_design.sql（MySQL，17 张表）
--       backend/src/main/resources/db/kb_vector.sql（PostgreSQL，1 张向量表）
-- 维护：Architect Agent；变更须走契约变更流程（见 AGENTS.md「多 Agent 协同 SOP」）
-- 同步：docs/数据库设计.md、docs/接口文档.md、docs/部署文档.md、docs/TODO.md
-- 说明：
--   1. 本文是两份初始化脚本合并后的结构快照：MySQL 段在 house_design 库执行，
--      PostgreSQL 段在 kb_vector 库执行，请分段在对应客户端运行；
--   2. 全部为逻辑外键（实体只存 Long ID），无数据库级外键约束，完整性由应用层保证；
--   3. 规划中但尚未落库的表（t_ai_session、t_ai_message，需求 A-13）不在本快照内，
--      实现时由 Architect 更新本文件并升版本；
--   4. Redis 键与 RocketMQ 主题不属于本文件，见 docs/数据库设计.md「Redis 键设计」与 trd.md。
-- ============================================================

-- ============================================================
-- 第一部分：MySQL 8（house_design 库，17 张表）
-- ============================================================

-- 用户表
CREATE TABLE IF NOT EXISTS `t_user` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户 ID',
    `username` VARCHAR(64) NOT NULL COMMENT '用户名；邮箱注册时由用户填写，3-32 字符',
    `email` VARCHAR(128) DEFAULT NULL COMMENT '邮箱（A-11 邮箱注册/登录）',
    `password` VARCHAR(255) DEFAULT NULL COMMENT '密码（BCrypt 加密存储）',
    `nickname` VARCHAR(64) DEFAULT NULL COMMENT '昵称，默认取 username',
    `avatar` VARCHAR(255) DEFAULT NULL COMMENT '头像 URL',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间（不可更新）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    UNIQUE KEY `uk_email` (`email`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '用户表';

-- 设计项目表
CREATE TABLE IF NOT EXISTS `t_design_project` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '项目 ID',
    `user_id` BIGINT NOT NULL COMMENT '归属用户（逻辑外键 → t_user.id）',
    `name` VARCHAR(128) NOT NULL COMMENT '项目名称',
    `description` VARCHAR(512) DEFAULT NULL COMMENT '项目描述',
    `style` VARCHAR(512) DEFAULT NULL COMMENT '用户自定义风格要求（自由文本，如「原木色、温馨、多绿植」）',
    `style_label` VARCHAR(32) DEFAULT NULL COMMENT '预设风格 code（DesignStyle，如 modern-minimalist）',
    `design_image_path` VARCHAR(512) DEFAULT NULL COMMENT '设计图相对路径（storage 下）',
    `design_image_url` VARCHAR(512) DEFAULT NULL COMMENT '设计图可访问 URL',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '设计项目表';

-- AI 生成任务表
CREATE TABLE IF NOT EXISTS `t_generated_model` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务 ID',
    `project_id` BIGINT NOT NULL COMMENT '所属项目（逻辑外键 → t_design_project.id）',
    `user_id` BIGINT NOT NULL COMMENT '发起用户（逻辑外键 → t_user.id）',
    `status` VARCHAR(16) NOT NULL COMMENT '状态：PENDING/PROCESSING/SUCCESS/FAILED',
    `provider` VARCHAR(32) DEFAULT NULL COMMENT 'AI 提供方（bailian）',
    `model_url` VARCHAR(512) DEFAULT NULL COMMENT '3D 模型（glb/gltf）URL',
    `preview_image_url` VARCHAR(512) DEFAULT NULL COMMENT '预览缩略图 URL',
    `panorama_url` VARCHAR(512) DEFAULT NULL COMMENT '全景图 URL（生成成功时填充入口房间效果图）',
    `scene_config` LONGTEXT DEFAULT NULL COMMENT '3D 场景 JSON（程序化渲染用）',
    `error_message` VARCHAR(1024) DEFAULT NULL COMMENT '失败原因',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_project_id` (`project_id`),
    KEY `idx_user_id` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = 'AI 生成任务表';

-- 帖子表
CREATE TABLE IF NOT EXISTS `t_post` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '帖子 ID',
    `user_id` BIGINT NOT NULL COMMENT '作者（逻辑外键 → t_user.id）',
    `content` TEXT DEFAULT NULL COMMENT '帖子正文',
    `images` TEXT DEFAULT NULL COMMENT '图片 URL 列表（JSON 字符串 ↔ List<String>）',
    `like_count` INT NOT NULL DEFAULT 0 COMMENT '点赞数（冗余计数器）',
    `comment_count` INT NOT NULL DEFAULT 0 COMMENT '评论数（冗余计数器）',
    `delivery_mode` TINYINT NOT NULL DEFAULT 0 COMMENT '分发模式（C-13）：0=PUSH写扩散 1=PULL读扩散',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_user_mode_created` (`user_id`, `delivery_mode`, `created_at`, `id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '帖子表';

-- 帖子评论表（两级：parent_id NULL=顶层评论，非NULL=回复某条评论）
CREATE TABLE IF NOT EXISTS `t_post_comment` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '评论 ID',
    `post_id` BIGINT NOT NULL COMMENT '所属帖子（逻辑外键 → t_post.id）',
    `user_id` BIGINT NOT NULL COMMENT '评论者（逻辑外键 → t_user.id）',
    `parent_id` BIGINT DEFAULT NULL COMMENT '被回复的评论 ID（NULL=顶层评论；非NULL=该评论的回复）',
    `reply_to_user_id` BIGINT DEFAULT NULL COMMENT '被回复评论的作者（逻辑外键 → t_user.id；前端据此显示"回复 xxx"，顶层评论为 NULL）',
    `content` TEXT DEFAULT NULL COMMENT '评论文字（与 images 至少填一个）',
    `images` TEXT DEFAULT NULL COMMENT '评论图片 URL 列表（JSON 字符串 ↔ List<String>）',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_post_id` (`post_id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_parent_id` (`parent_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '帖子评论表';

-- 帖子点赞表
CREATE TABLE IF NOT EXISTS `t_post_like` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `post_id` BIGINT NOT NULL COMMENT '被赞帖子（逻辑外键 → t_post.id）',
    `user_id` BIGINT NOT NULL COMMENT '点赞用户（逻辑外键 → t_user.id）',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '点赞时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_post_user` (`post_id`, `user_id`),
    KEY `idx_user_id` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '帖子点赞表';

-- 评论点赞表（独立于帖子点赞，仅存评论的点赞）
CREATE TABLE IF NOT EXISTS `t_comment_like` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `comment_id` BIGINT NOT NULL COMMENT '被赞评论（逻辑外键 → t_post_comment.id）',
    `user_id` BIGINT NOT NULL COMMENT '点赞用户（逻辑外键 → t_user.id）',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '点赞时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_comment_user` (`comment_id`, `user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '评论点赞表';

-- 知识库文档表
CREATE TABLE IF NOT EXISTS `t_kb_document` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '文档 ID',
    `title` VARCHAR(255) NOT NULL COMMENT '文档标题',
    `source_type` VARCHAR(16) NOT NULL DEFAULT 'FILE' COMMENT 'FILE/URL/TEXT',
    `file_name` VARCHAR(255) NULL COMMENT '原始文件名',
    `file_ext` VARCHAR(16) NULL COMMENT '扩展名',
    `oss_url` VARCHAR(512) NULL COMMENT '原文件 OSS 地址',
    `raw_content` LONGTEXT NULL COMMENT '纯文本来源（TEXT）的原始正文，供切块、重建索引与内容详情阅读使用；文件来源为空',
    `checksum` CHAR(64) NULL COMMENT 'SHA-256 十六进制，用于去重',
    `visibility` VARCHAR(16) NOT NULL DEFAULT 'PUBLIC' COMMENT 'PUBLIC/PRIVATE',
    `owner_user_id` BIGINT NULL COMMENT '私有文档归属用户',
    `status` VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARSING/INDEXING/READY/FAILED',
    `error_message` VARCHAR(1024) NULL COMMENT '失败原因',
    `version` INT NOT NULL DEFAULT 1 COMMENT '文档版本，重建索引时递增',
    `chunk_count` INT NOT NULL DEFAULT 0 COMMENT '当前版本分块数',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_status` (`status`),
    KEY `idx_owner_visibility` (`owner_user_id`, `visibility`),
    KEY `idx_checksum` (`checksum`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '知识库文档表';

-- 知识库分片表
CREATE TABLE IF NOT EXISTS `t_kb_chunk` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '分块 ID',
    `document_id` BIGINT NOT NULL COMMENT '所属文档',
    `version` INT NOT NULL COMMENT '文档版本',
    `chunk_no` INT NOT NULL COMMENT '文档内序号，从 0 开始',
    `heading` VARCHAR(255) NULL COMMENT '所属章节标题',
    `content` TEXT NOT NULL COMMENT '分块正文',
    `content_hash` CHAR(64) NOT NULL COMMENT '分块内容 SHA-256，用于去重',
    `token_count` INT NOT NULL DEFAULT 0 COMMENT '估算 token 数',
    `char_count` INT NOT NULL DEFAULT 0 COMMENT '字符数',
    `is_active` TINYINT NOT NULL DEFAULT 1 COMMENT '1=当前版本有效，0=历史版本',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_doc_ver_chunk` (
        `document_id`,
        `version`,
        `chunk_no`
    ),
    KEY `idx_doc_active` (`document_id`, `is_active`),
    KEY `idx_content_hash` (`content_hash`),
    FULLTEXT KEY `ft_content` (`heading`, `content`)
    WITH
        PARSER ngram
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '知识库分块表';

-- 材料库：给 Agent 工具查价用，不做向量化。
-- 价格是精确数字，必须整行命中，不能让模型"语义检索"出一个大概的价格。
CREATE TABLE IF NOT EXISTS `t_material` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `name` VARCHAR(128) NOT NULL COMMENT '材料名称，如「强化复合地板 橡木纹」',
    `category` VARCHAR(32) NOT NULL COMMENT '品类：FLOOR/WALL/BOARD/PAINT/HARDWARE/LIGHT/SANITARY',
    `spec` VARCHAR(128) NULL COMMENT '规格，如「1220×2440×18mm」',
    `unit` VARCHAR(16) NOT NULL COMMENT '计价单位：㎡ / m / 片 / 套',
    `unit_price` DECIMAL(10, 2) NOT NULL COMMENT '参考单价（元，含税）',
    `brand` VARCHAR(64) NULL COMMENT '品牌',
    `eco_level` VARCHAR(16) NULL COMMENT '环保等级：E1/E0/ENF，仅板材类有效',
    `style_tags` VARCHAR(255) NULL COMMENT '适配风格，逗号分隔，如「北欧,日式」',
    `remark` VARCHAR(512) NULL COMMENT '备注：施工注意、适用场景',
    `is_active` TINYINT NOT NULL DEFAULT 1 COMMENT '1=可选用，0=已下架',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_category` (`category`),
    KEY `idx_active_price` (`is_active`, `unit_price`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '材料库表';

-- 计价规则表：施工工序的人工+辅料单价，报价工具按 code 精确取用。
-- price_tier 用于支撑「基础/中档/高档」三档估算，对应模糊预算下给区间而不是给单点。
CREATE TABLE IF NOT EXISTS `t_price_rule` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code` VARCHAR(64) NOT NULL COMMENT '规则编码，工具按 code 精确匹配',
    `name` VARCHAR(128) NOT NULL COMMENT '规则名称，如「墙面乳胶漆（含腻子）」',
    `work_type` VARCHAR(32) NOT NULL COMMENT '工序：DEMOLITION/PLUMBING/ELECTRIC/TILE/CARPENTRY/PAINT/INSTALL/DESIGN',
    `calc_type` VARCHAR(16) NOT NULL COMMENT '计算方式：AREA 面积 / LENGTH 长度 / QUANTITY 件数 / FIXED 一口价',
    `unit` VARCHAR(16) NOT NULL COMMENT '计价单位：㎡ / m / 件 / 项',
    `unit_price` DECIMAL(10, 2) NOT NULL COMMENT '单价（元）',
    `price_tier` VARCHAR(16) NOT NULL DEFAULT 'STANDARD' COMMENT '档次：BASIC 基础 / STANDARD 中档 / PREMIUM 高档',
    `min_charge` DECIMAL(10, 2) NULL COMMENT '最低收费，小面积时不低于此价',
    `remark` VARCHAR(512) NULL COMMENT '备注：包含范围、不含项',
    `is_active` TINYINT NOT NULL DEFAULT 1 COMMENT '1=启用，0=停用',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_tier` (`code`, `price_tier`),
    KEY `idx_work_type` (`work_type`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '计价规则表';

-- 关注关系表（R-1 / R-2）：单向关注记录；A→B 与 B→A 同时存在即好友
CREATE TABLE IF NOT EXISTS `t_follow` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `follower_id` BIGINT NOT NULL COMMENT '关注者用户 ID（逻辑外键 → t_user.id）',
    `followee_id` BIGINT NOT NULL COMMENT '被关注者用户 ID（逻辑外键 → t_user.id）',
    `is_read` TINYINT NOT NULL DEFAULT 0 COMMENT '被关注者是否已读该条关注通知：0 未读 / 1 已读',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '关注时间（用于过滤关注前旧帖与关注通知时间）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_follower_followee` (`follower_id`, `followee_id`),
    KEY `idx_followee` (`followee_id`),
    KEY `idx_followee_follower` (`followee_id`, `follower_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '关注关系表';

-- 关注动态已读记录表（R-4）：记录上次进入关注信息流的时间，用于计算小圈红点
CREATE TABLE IF NOT EXISTS `t_follow_feed_read` (
    `user_id` BIGINT NOT NULL COMMENT '用户 ID（逻辑外键 → t_user.id）',
    `last_read_at` DATETIME NOT NULL COMMENT '上次进入关注信息流的时间',
    `last_read_post_id` BIGINT DEFAULT NULL COMMENT '上次进入关注流时库中最大帖子 ID（同秒内新帖去重，避免漏计红点）',
    PRIMARY KEY (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '关注动态已读记录表';

-- 私信会话表（R-3）：有序用户对唯一，含双方未读冗余计数
CREATE TABLE IF NOT EXISTS `t_conversation` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '会话 ID',
    `low_user_id` BIGINT NOT NULL COMMENT '参与者中较小的用户 ID（逻辑外键 → t_user.id）',
    `high_user_id` BIGINT NOT NULL COMMENT '参与者中较大的用户 ID（逻辑外键 → t_user.id）',
    `last_message_id` BIGINT DEFAULT NULL COMMENT '最后一条消息 ID',
    `last_message_preview` VARCHAR(255) DEFAULT NULL COMMENT '最后一条消息摘要',
    `last_message_at` DATETIME DEFAULT NULL COMMENT '最后一条消息时间（会话列表排序依据）',
    `low_unread` INT NOT NULL DEFAULT 0 COMMENT 'low_user_id 的未读消息数',
    `high_unread` INT NOT NULL DEFAULT 0 COMMENT 'high_user_id 的未读消息数',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_pair` (`low_user_id`, `high_user_id`),
    KEY `idx_high_last` (`high_user_id`, `last_message_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '私信会话表';

-- 私信消息表（R-3）：仅好友可发送，纯文本 1–500 字
CREATE TABLE IF NOT EXISTS `t_private_message` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '消息 ID',
    `conversation_id` BIGINT NOT NULL COMMENT '所属会话（逻辑外键 → t_conversation.id）',
    `sender_id` BIGINT NOT NULL COMMENT '发送者用户 ID',
    `receiver_id` BIGINT NOT NULL COMMENT '接收者用户 ID',
    `content` VARCHAR(500) NOT NULL COMMENT '纯文本消息内容（去除首尾空白后 1–500 字）',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
    PRIMARY KEY (`id`),
    KEY `idx_conversation_id` (`conversation_id`, `id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '私信消息表';

-- 发帖扇出任务表（C-13）：与帖子同事务登记，仅 PUSH 帖子；记录消费进度支持断点续跑
CREATE TABLE IF NOT EXISTS `t_feed_outbox` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `post_id` BIGINT NOT NULL COMMENT '帖子 ID（逻辑外键 → t_post.id）',
    `author_id` BIGINT NOT NULL COMMENT '作者用户 ID（逻辑外键 → t_user.id）',
    `delivery_mode` TINYINT NOT NULL DEFAULT 0 COMMENT '分发模式快照：0=PUSH 1=PULL',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '任务状态：0=PENDING 1=SENT 2=DONE 3=FAILED',
    `cursor_follower_id` BIGINT NOT NULL DEFAULT 0 COMMENT '已处理到的粉丝分页游标（本批最大 follower_id）',
    `retry_count` INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
    `next_retry_at` DATETIME DEFAULT NULL COMMENT '下次允许重试时间',
    `last_error` VARCHAR(512) DEFAULT NULL COMMENT '最近一次失败原因（截断，不含敏感信息）',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_post_id` (`post_id`),
    KEY `idx_status_next_retry` (`status`, `next_retry_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '发帖扇出任务表';

-- 站内通知表（R-6）：系统通知（生成成功/失败）与互动消息（点赞/评论/回复）；「新关注我的」仍复用 t_follow.is_read
CREATE TABLE IF NOT EXISTS `t_notification` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '通知 ID',
    `user_id` BIGINT NOT NULL COMMENT '接收者用户 ID（逻辑外键 → t_user.id）',
    `category` TINYINT NOT NULL COMMENT '通知分类：1=系统通知 2=互动消息',
    `type` TINYINT NOT NULL COMMENT '通知类型：1=生成成功 2=生成失败 3=帖子被赞 4=帖子被评论 5=评论被回复',
    `actor_id` BIGINT DEFAULT NULL COMMENT '互动触发者用户 ID（逻辑外键 → t_user.id），系统通知为 NULL',
    `post_id` BIGINT DEFAULT NULL COMMENT '关联帖子 ID（逻辑外键 → t_post.id）',
    `comment_id` BIGINT DEFAULT NULL COMMENT '关联评论/回复 ID（逻辑外键 → t_post_comment.id）',
    `project_id` BIGINT DEFAULT NULL COMMENT '关联设计项目 ID（逻辑外键 → t_design_project.id）',
    `task_id` BIGINT DEFAULT NULL COMMENT '关联生成任务 ID（逻辑外键 → t_generated_model.id）',
    `title` VARCHAR(128) NOT NULL COMMENT '通知标题快照',
    `content` VARCHAR(512) NOT NULL COMMENT '通知正文快照',
    `is_read` TINYINT NOT NULL DEFAULT 0 COMMENT '是否已读：0 未读 1 已读',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_cat_created` (`user_id`, `category`, `created_at`, `id`),
    KEY `idx_user_cat_read` (`user_id`, `category`, `is_read`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '站内通知表';

-- ============================================================
-- 第二部分：PostgreSQL 16 + pgvector（kb_vector 库，1 张向量表）
-- 注意：以下语句须连接到 kb_vector 库执行，不要与 MySQL 段混跑
-- ============================================================

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS kb_chunk_vector (
    chunk_id BIGINT PRIMARY KEY,
    document_id BIGINT NOT NULL,
    version INT NOT NULL,
    embedding vector (1024) NOT NULL,
    model VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_kb_vec_doc ON kb_chunk_vector (document_id, version);

CREATE INDEX IF NOT EXISTS idx_kb_vec_hnsw ON kb_chunk_vector USING hnsw (embedding vector_cosine_ops);
