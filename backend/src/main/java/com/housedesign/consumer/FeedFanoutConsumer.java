package com.housedesign.consumer;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import com.housedesign.Service.FeedFanoutService;
import com.housedesign.common.FeedConstants;
import com.housedesign.dto.message.FeedFanoutMessage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 发帖扇出消息消费者（C-13）。
 *
 * <p>消费 feed-fanout-topic 普通消息，委托 FeedFanoutService 分页拉取粉丝并批量写收件箱；
 * 异常向上抛出触发 RocketMQ 重试，消费幂等、可断点续跑。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
@RocketMQMessageListener(topic = FeedConstants.FEED_FANOUT_TOPIC,
        consumerGroup = FeedConstants.FEED_FANOUT_GROUP)
public class FeedFanoutConsumer implements RocketMQListener<FeedFanoutMessage> {

    /** 扇出服务，负责具体分页拉粉丝与写收件箱逻辑。 */
    private final FeedFanoutService feedFanoutService;

    /**
     * 消费扇出消息。
     *
     * @param message 扇出消息体
     */
    @Override
    public void onMessage(FeedFanoutMessage message) {
        log.info("收到扇出消息：outboxId={}, postId={}",
                message == null ? null : message.getOutboxId(),
                message == null ? null : message.getPostId());
        feedFanoutService.handleFanoutMessage(message);
    }
}
