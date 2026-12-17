package com.housedesign.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import lombok.Getter;
import lombok.Setter;

/**
 * 高并发动态流与点赞计数配置（C-13），绑定 application.yml 的 app.feed.* 配置项。
 *
 * <p>阈值、收件箱容量、回填条数、扇出分页大小、outbox 重试与对账周期均可通过环境变量覆盖，
 * 便于测试环境调低阈值验证大 V 读扩散与快速对账。</p>
 */
@Component
@Getter
@Setter
@ConfigurationProperties(prefix = "app.feed")
public class FeedProperties {

    /** 推/拉分发阈值：发帖时作者粉丝数超过该值走读扩散（PULL），否则写扩散（PUSH） */
    private int fanoutThreshold = 100000;

    /** 单用户收件箱 ZSet 保留的最大帖子数，超出裁剪最旧条目 */
    private int inboxMaxSize = 1000;

    /** 关注时回填作者近期帖子条数（仅普通作者 PUSH；大 V 走读扩散天然可见历史帖） */
    private int backfillPostLimit = 50;

    /** 扇出消费端每次分页拉取粉丝数量 */
    private int fanoutPageSize = 500;

    /** outbox SENT 状态超时未完成视为可能丢消息，中继重发（秒） */
    private int outboxSentTimeoutSeconds = 60;

    /** outbox 最大重试次数，超过置 FAILED 并告警 */
    private int outboxMaxRetry = 10;

    /** 点赞计数延迟回写 RocketMQ 延迟级别（默认 3 对应 10s） */
    private int likeFlushDelayLevel = 3;

    /** 点赞计数定时对账周期（毫秒） */
    private long likeReconcileIntervalMs = 60000L;

    /** 对账热帖扫描窗口（小时） */
    private int reconcileHotWindowHours = 24;
}
