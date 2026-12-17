package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Data;

/**
 * 关注通知列表条目响应体：关注了当前用户的用户信息与关注时间。
 */
@Data
public class FollowNotificationResponse {

    /** 关注者用户 ID */
    private Long userId;

    /** 关注者昵称 */
    private String nickname;

    /** 关注者头像 URL，可为 null */
    private String avatar;

    /** 关注时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime followedAt;

    /** 当前用户是否已回关该用户 */
    private Boolean following;

    /** 当前用户与该用户是否好友（互关） */
    private Boolean friend;
}
