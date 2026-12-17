package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Data;

/**
 * 私信会话列表条目响应体。
 */
@Data
public class ConversationResponse {

    /** 会话 ID */
    private Long conversationId;

    /** 对方用户 ID */
    private Long peerId;

    /** 对方昵称 */
    private String peerNickname;

    /** 对方头像 URL，可为 null */
    private String peerAvatar;

    /** 最后一条消息摘要 */
    private String lastMessagePreview;

    /** 最后一条消息时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime lastMessageAt;

    /** 当前用户在该会话的未读消息数 */
    private Integer unreadCount;

    /** 双方当前是否仍为好友（可继续发送） */
    private Boolean canSend;
}
