package com.housedesign.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.housedesign.Service.FeedFanoutService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 发帖扇出任务中继定时任务（C-13）。
 *
 * <p>周期扫描 t_feed_outbox，将待投递与 SENT 超时任务重新发送到 RocketMQ，
 * 保证帖子发布后扇出任务不丢；单次异常不影响下一周期执行。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FeedOutboxRelay {

    /** 扇出服务，负责扫描 outbox 并投递消息。 */
    private final FeedFanoutService feedFanoutService;

    /**
     * 定时中继扫描（默认 1s 一次，启动后 5s 首次执行）。
     */
    @Scheduled(fixedDelayString = "${app.feed.outbox-relay-interval-ms:1000}",
            initialDelayString = "${app.feed.outbox-relay-initial-delay-ms:5000}")
    public void relay() {
        try {
            feedFanoutService.relayPendingOutbox();
        } catch (Exception e) {
            log.warn("扇出任务中继执行异常：{}", e.getMessage());
        }
    }
}
