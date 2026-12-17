package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Data;

/**
 * 我的好友列表条目响应体：好友资料 + 私信未读与最后消息摘要。
 */
@Data
public class FriendResponse {

    /** 好友用户 ID */
    private Long id;

    /** 好友昵称 */
    private String nickname;

    /** 好友头像 URL，可为 null */
    private String avatar;

    /** 当前用户与该好友会话的未读消息数；无会话为 0 */
    private Integer unreadCount;

    /** 最后一条消息摘要；无会话为 null */
    private String lastMessagePreview;

    /** 最后一条消息时间；无会话为 null */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime lastMessageAt;
}
