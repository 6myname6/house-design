package com.housedesign.dto.cache;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子详情缓存值（C-14），存于 Redis `post:detail:{postId}`。
 *
 * <p>仅包含帖子的准静态基础展示字段与 {@code commentCount}，与 {@link com.housedesign.dto.response.PostResponse}
 * 的基础字段一一对应；{@code likeCount}（实时点赞链路）与 {@code likedByMe}（按当前用户）不入共享缓存，
 * 响应装配时由 Service 实时补齐，{@code comments} 固定为空数组。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PostBaseCache {

    /** 帖子 ID（对应 PostResponse.id） */
    private Long id;

    /** 发布者用户 ID（对应 PostResponse.userId） */
    private Long userId;

    /** 发布者昵称（对应 PostResponse.authorName） */
    private String authorName;

    /** 发布者头像 URL（对应 PostResponse.authorAvatar） */
    private String authorAvatar;

    /** 帖子正文（对应 PostResponse.content） */
    private String content;

    /** 帖子图片 URL 列表（对应 PostResponse.images） */
    private List<String> images;

    /** 帖子创建时间（对应 PostResponse.createdAt，时间格式与接口响应保持一致） */
    @JsonFormat
    private LocalDateTime createdAt;

    /** 帖子累计评论数（对应 PostResponse.commentCount，写路径评论变化后失效缓存） */
    private Integer commentCount;
}
