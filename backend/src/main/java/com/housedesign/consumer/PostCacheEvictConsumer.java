package com.housedesign.consumer;

import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import com.housedesign.Service.PostCacheService;
import com.housedesign.common.PostCacheConstants;
import com.housedesign.dto.message.PostCacheEvictMessage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 帖子缓存失效广播消费者（C-14）。
 *
 * <p>以 BROADCASTING 模式消费 post-cache-evict-topic，每个实例都收到消息并移除本机本地热点缓存
 * 中的对应帖子条目。消费动作幂等（重复移除无副作用）；解析失败或处理异常仅告警并确认消费，
 * 不阻塞广播——兜底由热点预热周期（30s）与本地条目物理 TTL 完成。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
@RocketMQMessageListener(topic = PostCacheConstants.CACHE_EVICT_TOPIC,
        consumerGroup = PostCacheConstants.CACHE_EVICT_GROUP,
        messageModel = MessageModel.BROADCASTING)
public class PostCacheEvictConsumer implements RocketMQListener<PostCacheEvictMessage> {

    /** 帖子缓存服务：消费端仅需移除本机本地热点条目。 */
    private final PostCacheService postCacheService;

    /**
     * 消费失效广播消息，移除本机本地热点缓存中的指定帖子。
     *
     * <p>广播模式不追求重试补偿：异常记 warn 后确认消费，依赖预热周期兜底。</p>
     *
     * @param message 失效广播消息体
     */
    @Override
    public void onMessage(PostCacheEvictMessage message) {
        if (message == null || message.getPostId() == null) {
            log.warn("忽略非法帖子缓存失效消息：{}", message);
            return;
        }
        try {
            postCacheService.removeLocalHot(message.getPostId());
            log.info("帖子缓存失效广播消费完成：postId={}, reason={}",
                    message.getPostId(), message.getReason());
        } catch (Exception e) {
            // 广播消费不重试：本地条目由物理 TTL 与预热周期兜底清理
            log.warn("帖子缓存失效广播消费失败，已忽略：postId={}, reason={}, error={}",
                    message.getPostId(), message.getReason(), e.getMessage());
        }
    }
}
