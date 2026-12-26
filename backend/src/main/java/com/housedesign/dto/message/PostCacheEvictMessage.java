package com.housedesign.dto.message;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子缓存失效广播消息体，对应 RocketMQ 广播主题 post-cache-evict-topic（C-14）。
 *
 * <p>删帖、评论/回复/删除评论在数据库事务提交后发送，各实例消费后移除本地热点缓存中的对应帖子。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PostCacheEvictMessage {

    /** 帖子 ID */
    private Long postId;

    /** 失效原因：DELETE_POST / COMMENT_ADDED / COMMENT_REPLIED / COMMENT_DELETED */
    private String reason;

    /** 消息生成时间（毫秒时间戳） */
    private Long timestamp;
}
