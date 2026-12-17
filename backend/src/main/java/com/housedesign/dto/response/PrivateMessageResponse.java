package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Data;

/**
 * 私信消息响应体。
 */
@Data
public class PrivateMessageResponse {

    /** 消息 ID */
    private Long id;

    /** 所属会话 ID */
    private Long conversationId;

    /** 发送者 ID */
    private Long senderId;

    /** 接收者 ID */
    private Long receiverId;

    /** 消息内容（纯文本） */
    private String content;

    /** 发送时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime createdAt;
}
