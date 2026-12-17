package com.housedesign.dto.message;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发帖扇出消息体，对应 RocketMQ 主题 feed-fanout-topic（C-13）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FeedFanoutMessage {

    /** 发帖扇出任务 ID（t_feed_outbox.id） */
    private Long outboxId;

    /** 帖子 ID */
    private Long postId;

    /** 作者用户 ID */
    private Long authorId;

    /** 帖子发布时间（ISO-8601 字符串，用于计算 ZSet score） */
    private String createdAt;
}
