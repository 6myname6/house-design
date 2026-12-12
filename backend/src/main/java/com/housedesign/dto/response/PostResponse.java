package com.housedesign.dto.response;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 装修圈子帖子响应体，包含帖子正文、作者信息、互动统计及评论列表。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PostResponse {
    /** 帖子 ID */
    private Long id;

    /** 发布者用户 ID */
    private Long userId;

    /** 发布者昵称，由 Service 层查询用户信息后补全 */
    private String authorName;

    /** 发布者头像可访问 URL，由 Service 层补全 */
    private String authorAvatar;

    /** 帖子正文；纯图片帖子可能为 null 或空白 */
    private String content;

    /** 帖子图片 URL 列表；纯文字帖子可能为空 */
    private List<String> images;

    /** 帖子累计点赞数 */
    private Integer likeCount;

    /** 帖子累计评论数，包含回复 */
    private Integer commentCount;

    /** 当前登录用户是否已点赞该帖子；true=已赞，false=未赞 */
    private boolean likedByMe;

    /** 帖子创建时间 */
    @JsonFormat
    private LocalDateTime createdAt;

    /** 帖子关联的评论列表；当前响应不内嵌具体评论时为空列表 */
    private List<CommentResponse> comments;
}
