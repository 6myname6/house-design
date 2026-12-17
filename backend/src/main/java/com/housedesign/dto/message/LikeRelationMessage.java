package com.housedesign.dto.message;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 点赞关系有序消息体，对应 RocketMQ 顺序主题 like-relation-topic（C-13）。
 *
 * <p>顺序分区键为 userId，保证同一用户的点赞/取消点赞按发生顺序落库。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LikeRelationMessage {

    /** 帖子 ID */
    private Long postId;

    /** 点赞用户 ID（同时作为顺序消息分区键） */
    private Long userId;

    /** true=点赞 / false=取消点赞 */
    private Boolean liked;

    /** 切换后的计数版本号（排障/追踪用） */
    private Long version;

    /** 操作发生时间毫秒时间戳 */
    private Long occurredAt;
}
