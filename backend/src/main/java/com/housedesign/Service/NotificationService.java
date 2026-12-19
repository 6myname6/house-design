package com.housedesign.Service;

import com.housedesign.dto.response.InteractionNotificationResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.SystemNotificationResponse;

/**
 * 站内通知服务：系统通知（生成成功/失败）与互动消息（帖子被赞/被评论/评论被回复）的写入与查询。
 *
 * <p>通知写入均为 best-effort（内部吞掉异常只记日志），不得影响生成、点赞、评论等主流程；
 * 列表查询按分类倒序分页，请求开始时先把当前用户该分类的全部未读通知置为已读。</p>
 */
public interface NotificationService {

    /** 通知分类：系统通知（生成成功/失败） */
    int CATEGORY_SYSTEM = 1;
    /** 通知分类：互动消息（帖子被赞/被评论/评论被回复） */
    int CATEGORY_INTERACTION = 2;

    /** 通知类型：生成成功 */
    int TYPE_GENERATION_SUCCESS = 1;
    /** 通知类型：生成失败 */
    int TYPE_GENERATION_FAILED = 2;
    /** 通知类型：帖子被赞 */
    int TYPE_POST_LIKED = 3;
    /** 通知类型：帖子被评论 */
    int TYPE_POST_COMMENTED = 4;
    /** 通知类型：评论被回复 */
    int TYPE_COMMENT_REPLIED = 5;

    /**
     * 写入装修效果图生成结果系统通知（成功或失败）。
     *
     * @param userId 接收者用户 ID（任务所属用户）
     * @param projectId 关联设计项目 ID
     * @param taskId 关联生成任务 ID
     * @param success true=生成成功，false=生成失败
     * @param errorMessage 失败原因（成功时可为 null）
     */
    void notifyGenerationResult(Long userId, Long projectId, Long taskId, boolean success, String errorMessage);

    /**
     * 写入帖子被赞互动消息；帖子不存在或自赞时跳过。
     *
     * @param postId 被赞帖子 ID
     * @param actorId 点赞用户 ID
     */
    void notifyPostLiked(Long postId, Long actorId);

    /**
     * 写入帖子被评论互动消息；帖子不存在或自评时跳过。
     *
     * @param postId 被评论帖子 ID
     * @param actorId 评论者用户 ID
     * @param commentId 新评论 ID
     * @param commentContent 评论正文（图片评论可为空）
     */
    void notifyPostCommented(Long postId, Long actorId, Long commentId, String commentContent);

    /**
     * 写入评论被回复互动消息；被回复者为本人时跳过。
     *
     * @param repliedUserId 被回复评论的作者用户 ID
     * @param actorId 回复者用户 ID
     * @param postId 所属帖子 ID
     * @param replyId 新回复 ID
     * @param replyContent 回复正文（图片回复可为空）
     */
    void notifyCommentReplied(Long repliedUserId, Long actorId, Long postId, Long replyId, String replyContent);

    /**
     * 分页查询当前用户的系统通知，按通知时间倒序；请求即把系统通知未读批量置已读。
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 系统通知分页结果
     */
    PageResult<SystemNotificationResponse> listSystem(int pageNum, int pageSize);

    /**
     * 分页查询当前用户的互动消息，按通知时间倒序；请求即把互动消息未读批量置已读。
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 互动消息分页结果
     */
    PageResult<InteractionNotificationResponse> listInteractions(int pageNum, int pageSize);

    /**
     * 统计当前用户指定分类的未读通知数。
     *
     * @param category 通知分类：1=系统通知 / 2=互动消息
     * @return 未读通知数
     */
    int countUnread(int category);
}
