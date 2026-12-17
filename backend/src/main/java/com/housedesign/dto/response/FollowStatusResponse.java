package com.housedesign.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 关注/取消关注操作结果响应体。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class FollowStatusResponse {

    /** 当前用户是否已关注目标用户（关注接口恒为 true，取消关注恒为 false） */
    private Boolean following;

    /** 是否因互相关注成为好友 */
    private Boolean friend;

    /** 目标用户最新粉丝数 */
    private Integer followerCount;
}
