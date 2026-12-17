package com.housedesign.dto.response;

import lombok.Data;

/**
 * 用户摘要响应体：用于粉丝列表、关注列表等关系列表条目。
 */
@Data
public class UserSummaryResponse {

    /** 用户 ID */
    private Long id;

    /** 昵称 */
    private String nickname;

    /** 头像 URL，可为 null */
    private String avatar;

    /** 当前用户是否已关注该用户 */
    private Boolean following;

    /** 当前用户与该用户是否好友（双向关注） */
    private Boolean friend;
}
