package com.housedesign.dto.response;

import java.util.List;

import lombok.Data;

/**
 * 与指定用户的会话详情响应体：对方信息、好友状态与最新一页消息。
 */
@Data
public class ConversationDetailResponse {

    /** 对方用户 ID */
    private Long peerId;

    /** 对方昵称 */
    private String peerNickname;

    /** 对方头像 URL，可为 null */
    private String peerAvatar;

    /** 双方当前是否好友（决定能否发送） */
    private Boolean friend;

    /** 会话 ID；尚无消息时为 null */
    private Long conversationId;

    /** 消息总数；无会话为 0 */
    private Long total;

    /** 消息列表，按发送时间正序（页内升序） */
    private List<PrivateMessageResponse> messages;
}
