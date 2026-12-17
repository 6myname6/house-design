package com.housedesign.dto.response;

import lombok.Data;

/**
 * 用户公开主页响应体：展示公开资料、统计计数及与当前登录用户的关系状态。
 *
 * <p>不返回邮箱、密码等敏感信息。</p>
 */
@Data
public class UserProfileResponse {

    /** 用户 ID */
    private Long id;

    /** 昵称 */
    private String nickname;

    /** 头像 URL，可为 null */
    private String avatar;

    /** 发布的帖子数 */
    private Integer postCount;

    /** 粉丝数（关注该用户的人数） */
    private Integer followerCount;

    /** 该用户关注的人数 */
    private Integer followingCount;

    /** 当前用户是否已关注该用户 */
    private Boolean following;

    /** 该用户是否已关注当前用户 */
    private Boolean followedBy;

    /** 是否好友（双向关注） */
    private Boolean friend;

    /** 是否为当前登录用户本人 */
    private Boolean self;
}
