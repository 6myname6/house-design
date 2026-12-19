package com.housedesign.Service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.NotificationService;
import com.housedesign.Utils.UserContext;
import com.housedesign.dto.response.InteractionNotificationResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.SystemNotificationResponse;
import com.housedesign.entity.DesignProject;
import com.housedesign.entity.Notification;
import com.housedesign.entity.Post;
import com.housedesign.entity.User;
import com.housedesign.mapper.NotificationMapper;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.ProjectMapper;
import com.housedesign.mapper.UserMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 站内通知业务实现。
 *
 * <p>写入统一走 {@link #saveQuietly(Notification)}：任何入库异常只记告警日志，不向主业务抛出；
 * 系统通知与互动消息共用 t_notification 表，按 category 区分，列表接口请求即批量置已读。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements NotificationService {

    /** 通知标题最大长度，与 t_notification.title 列宽一致 */
    private static final int TITLE_MAX_LENGTH = 128;
    /** 通知正文最大长度，与 t_notification.content 列宽一致 */
    private static final int CONTENT_MAX_LENGTH = 512;
    /** 帖子/评论摘要预览长度 */
    private static final int PREVIEW_LENGTH = 60;
    /** 失败原因预览长度 */
    private static final int REASON_PREVIEW_LENGTH = 200;
    /** 触发者用户不存在时的昵称兜底 */
    private static final String UNKNOWN_NICKNAME = "某用户";

    /** 站内通知表 Mapper。 */
    private final NotificationMapper notificationMapper;
    /** 设计项目表 Mapper，用于补全系统通知中的项目名。 */
    private final ProjectMapper projectMapper;
    /** 帖子表 Mapper，用于解析帖子作者与生成帖子摘要。 */
    private final PostMapper postMapper;
    /** 用户表 Mapper，用于补全互动触发者昵称。 */
    private final UserMapper userMapper;

    /**
     * 截断字符串到指定最大长度，超长时末尾追加省略号。
     *
     * @param value 原始字符串
     * @param maxLength 最大长度（含省略号）
     * @return 截断后的字符串；入参为 null 时返回空串
     */
    private String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        if (maxLength <= 1) {
            return value.substring(0, maxLength);
        }
        return value.substring(0, maxLength - 1) + "…";
    }

    /**
     * 生成帖子/评论内容摘要：空白内容视为图片内容，连续空白收敛为单空格后截断。
     *
     * @param text 原始正文，可为 null 或空白
     * @return 摘要文本
     */
    private String previewText(String text) {
        if (text == null || text.isBlank()) {
            return "（图片）";
        }
        return truncate(text.trim().replaceAll("\\s+", " "), PREVIEW_LENGTH);
    }

    /**
     * 查询触发者昵称用于通知正文拼装；用户不存在或昵称为空时返回兜底昵称。
     *
     * @param userId 触发者用户 ID
     * @return 展示昵称
     */
    private String nicknameOf(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getNickname() == null || user.getNickname().isBlank()) {
            return UNKNOWN_NICKNAME;
        }
        return user.getNickname();
    }

    /**
     * 尽力写入一条通知：入库异常仅记录告警日志，不向调用方抛出，避免影响主业务流程。
     *
     * @param notification 待写入的通知实体
     */
    private void saveQuietly(Notification notification) {
        try {
            notification.setTitle(truncate(notification.getTitle(), TITLE_MAX_LENGTH));
            notification.setContent(truncate(notification.getContent(), CONTENT_MAX_LENGTH));
            notification.setIsRead(0);
            notification.setCreatedAt(LocalDateTime.now().withNano(0));
            notificationMapper.insert(notification);
        } catch (RuntimeException e) {
            log.warn("写入站内通知失败（不影响主流程）：userId={}, category={}, type={}, error={}",
                    notification.getUserId(), notification.getCategory(), notification.getType(), e.getMessage());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void notifyGenerationResult(Long userId, Long projectId, Long taskId, boolean success, String errorMessage) {
        if (userId == null) {
            return;
        }
        DesignProject project = projectId == null ? null : projectMapper.selectById(projectId);
        String projectName = project != null && project.getName() != null && !project.getName().isBlank()
                ? project.getName() : "未命名项目";
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setCategory(CATEGORY_SYSTEM);
        notification.setType(success ? TYPE_GENERATION_SUCCESS : TYPE_GENERATION_FAILED);
        notification.setProjectId(projectId);
        notification.setTaskId(taskId);
        if (success) {
            notification.setTitle("效果图生成完成");
            notification.setContent("你的项目《" + projectName + "》装修效果图已生成完成");
        } else {
            String reason = errorMessage == null || errorMessage.isBlank()
                    ? "未知错误" : truncate(errorMessage.trim().replaceAll("\\s+", " "), REASON_PREVIEW_LENGTH);
            notification.setTitle("效果图生成失败");
            notification.setContent("你的项目《" + projectName + "》生成失败：" + reason);
        }
        saveQuietly(notification);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void notifyPostLiked(Long postId, Long actorId) {
        if (postId == null || actorId == null) {
            return;
        }
        Post post = postMapper.selectById(postId);
        if (post == null || post.getUserId() == null || post.getUserId().equals(actorId)) {
            return;
        }
        String target = post.getContent() == null || post.getContent().isBlank()
                ? "（图片帖子）" : previewText(post.getContent());
        Notification notification = new Notification();
        notification.setUserId(post.getUserId());
        notification.setCategory(CATEGORY_INTERACTION);
        notification.setType(TYPE_POST_LIKED);
        notification.setActorId(actorId);
        notification.setPostId(postId);
        notification.setTitle("收到新点赞");
        notification.setContent(nicknameOf(actorId) + " 赞了你的帖子：" + target);
        saveQuietly(notification);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void notifyPostCommented(Long postId, Long actorId, Long commentId, String commentContent) {
        if (postId == null || actorId == null) {
            return;
        }
        Post post = postMapper.selectById(postId);
        if (post == null || post.getUserId() == null || post.getUserId().equals(actorId)) {
            return;
        }
        Notification notification = new Notification();
        notification.setUserId(post.getUserId());
        notification.setCategory(CATEGORY_INTERACTION);
        notification.setType(TYPE_POST_COMMENTED);
        notification.setActorId(actorId);
        notification.setPostId(postId);
        notification.setCommentId(commentId);
        notification.setTitle("收到新评论");
        notification.setContent(nicknameOf(actorId) + " 评论了你的帖子：" + previewText(commentContent));
        saveQuietly(notification);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void notifyCommentReplied(Long repliedUserId, Long actorId, Long postId, Long replyId, String replyContent) {
        if (repliedUserId == null || actorId == null || repliedUserId.equals(actorId)) {
            return;
        }
        Notification notification = new Notification();
        notification.setUserId(repliedUserId);
        notification.setCategory(CATEGORY_INTERACTION);
        notification.setType(TYPE_COMMENT_REPLIED);
        notification.setActorId(actorId);
        notification.setPostId(postId);
        notification.setCommentId(replyId);
        notification.setTitle("收到新回复");
        notification.setContent(nicknameOf(actorId) + " 回复了你的评论：" + previewText(replyContent));
        saveQuietly(notification);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<SystemNotificationResponse> listSystem(int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        // 打开子列表即清零系统通知未读
        notificationMapper.markCategoryRead(me, CATEGORY_SYSTEM);
        Page<Notification> page = notificationMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, me)
                        .eq(Notification::getCategory, CATEGORY_SYSTEM)
                        .orderByDesc(Notification::getCreatedAt)
                        .orderByDesc(Notification::getId));
        List<SystemNotificationResponse> records = new ArrayList<>();
        for (Notification notification : page.getRecords()) {
            SystemNotificationResponse resp = new SystemNotificationResponse();
            resp.setId(notification.getId());
            resp.setType(notification.getType());
            resp.setTitle(notification.getTitle());
            resp.setContent(notification.getContent());
            resp.setProjectId(notification.getProjectId());
            resp.setTaskId(notification.getTaskId());
            resp.setCreatedAt(notification.getCreatedAt());
            records.add(resp);
        }
        return new PageResult<>(page.getTotal(), records);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<InteractionNotificationResponse> listInteractions(int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        // 打开子列表即清零互动消息未读
        notificationMapper.markCategoryRead(me, CATEGORY_INTERACTION);
        Page<Notification> page = notificationMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, me)
                        .eq(Notification::getCategory, CATEGORY_INTERACTION)
                        .orderByDesc(Notification::getCreatedAt)
                        .orderByDesc(Notification::getId));
        List<Notification> notifications = page.getRecords();
        List<Long> actorIds = notifications.stream()
                .map(Notification::getActorId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, User> actorMap = actorIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(actorIds).stream().collect(Collectors.toMap(User::getId, u -> u));
        List<InteractionNotificationResponse> records = new ArrayList<>();
        for (Notification notification : notifications) {
            InteractionNotificationResponse resp = new InteractionNotificationResponse();
            resp.setId(notification.getId());
            resp.setType(notification.getType());
            resp.setActorId(notification.getActorId());
            User actor = notification.getActorId() == null ? null : actorMap.get(notification.getActorId());
            if (actor != null) {
                resp.setActorNickname(actor.getNickname());
                resp.setActorAvatar(actor.getAvatar());
            }
            resp.setPostId(notification.getPostId());
            resp.setCommentId(notification.getCommentId());
            resp.setTitle(notification.getTitle());
            resp.setContent(notification.getContent());
            resp.setCreatedAt(notification.getCreatedAt());
            records.add(resp);
        }
        return new PageResult<>(page.getTotal(), records);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int countUnread(int category) {
        Long me = UserContext.getUserId();
        long count = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, me)
                .eq(Notification::getCategory, category)
                .eq(Notification::getIsRead, 0));
        return Math.toIntExact(count);
    }
}
