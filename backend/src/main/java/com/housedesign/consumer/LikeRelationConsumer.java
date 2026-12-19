package com.housedesign.consumer;

import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import com.housedesign.common.FeedConstants;
import com.housedesign.dto.message.LikeRelationMessage;
import com.housedesign.mapper.PostLikeMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 点赞关系顺序消息消费者（C-13）。
 *
 * <p>以 ORDERLY 模式消费 like-relation-topic，按 userId 分区保证同一用户的点赞/取消点赞严格按序落库；
 * 写入使用 INSERT IGNORE / DELETE 幂等，异常向上抛出触发顺序队列重试，避免后续消息越过失败消息导致状态反转。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
@RocketMQMessageListener(topic = FeedConstants.LIKE_RELATION_TOPIC,
        consumerGroup = FeedConstants.LIKE_RELATION_GROUP,
        consumeMode = ConsumeMode.ORDERLY)
public class LikeRelationConsumer implements RocketMQListener<LikeRelationMessage> {

    /** 点赞关系 Mapper：幂等插入与删除 t_post_like。 */
    private final PostLikeMapper postLikeMapper;

    /**
     * 消费点赞关系消息：liked=true 幂等插入，liked=false 幂等删除。
     *
     * @param message 点赞关系顺序消息体
     */
    @Override
    public void onMessage(LikeRelationMessage message) {
        if (message == null || message.getPostId() == null
                || message.getUserId() == null || message.getLiked() == null) {
            log.warn("忽略非法点赞关系消息：{}", message);
            return;
        }
        if (Boolean.TRUE.equals(message.getLiked())) {
            postLikeMapper.insertIgnore(message.getPostId(), message.getUserId());
        } else {
            postLikeMapper.deleteByPostAndUser(message.getPostId(), message.getUserId());
        }
        log.info("点赞关系落库完成：postId={}, userId={}, liked={}, version={}",
                message.getPostId(), message.getUserId(), message.getLiked(), message.getVersion());
    }
}
