package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Data;

/**
 * 互动消息列表条目响应体：帖子被赞、帖子被评论、评论被回复。
 */
@Data
public class InteractionNotificationResponse {

    /** 通知 ID */
    private Long id;

    /** 通知类型：3=帖子被赞 / 4=帖子被评论 / 5=评论被回复 */
    private Integer type;

    /** 互动触发者用户 ID */
    private Long actorId;

    /** 互动触发者昵称；用户不存在时为 null */
    private String actorNickname;

    /** 互动触发者头像 URL，可为 null */
    private String actorAvatar;

    /** 关联帖子 ID，点击跳转 /posts/:postId */
    private Long postId;

    /** 关联评论/回复 ID：4=新评论 ID，5=新回复 ID，3=null */
    private Long commentId;

    /** 通知标题 */
    private String title;

    /** 通知正文快照 */
    private String content;

    /** 通知创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime createdAt;
}
