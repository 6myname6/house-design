package com.housedesign.dto.message;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 点赞计数延迟回写消息体，对应 RocketMQ 延迟主题 like-count-flush-topic（C-13）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LikeCountFlushMessage {

    /** 帖子 ID */
    private Long postId;

    /** 调度时的计数版本号（用于版本校验与是否重排判断） */
    private Long version;
}
