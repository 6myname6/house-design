package com.housedesign.common;

/**
 * 高并发动态流与点赞计数常量（C-13）。
 *
 * <p>集中管理 Redis 键前缀、RocketMQ 主题与消费组、分发模式与 outbox 状态枚举，
 * 键名与消息契约见 specs/003-feed-fanout-like-counter/data-model.md 与 contracts/mq-events.md。</p>
 */
public final class FeedConstants {

    /** 工具类禁止实例化 */
    private FeedConstants() {
    }

    /** 推模式收件箱 ZSet 键前缀：feed:inbox:{userId} */
    public static final String FEED_INBOX_PREFIX = "feed:inbox:";

    /** 读扩散关注作者集合 Set 键前缀：feed:pull_authors:{userId} */
    public static final String FEED_PULL_AUTHORS_PREFIX = "feed:pull_authors:";

    /** 已同步为读扩散大 V 的作者集合 Set 键：feed:tier:synced（TierSyncJob 防重复全量同步） */
    public static final String FEED_TIER_SYNCED_KEY = "feed:tier:synced";

    /** 帖子实时点赞计数键前缀：like:count:{postId} */
    public static final String LIKE_COUNT_PREFIX = "like:count:";

    /** 用户已点赞帖子集合键前缀：like:user:{userId} */
    public static final String LIKE_USER_PREFIX = "like:user:";

    /** 帖子点赞计数变更版本号键前缀：like:version:{postId} */
    public static final String LIKE_VERSION_PREFIX = "like:version:";

    /** 点赞计数延迟回写防抖标记键前缀：like:flush:scheduled:{postId} */
    public static final String LIKE_FLUSH_SCHEDULED_PREFIX = "like:flush:scheduled:";

    /** 对账候选热帖集合 ZSet 键：member=postId，score=最近操作时间毫秒 */
    public static final String LIKE_HOT_KEY = "like:hot";

    /** 对账任务分布式锁键 */
    public static final String LIKE_RECONCILE_LOCK_KEY = "like:reconcile:lock";

    /** 发帖扇出消息主题（普通消息） */
    public static final String FEED_FANOUT_TOPIC = "feed-fanout-topic";

    /** 发帖扇出消费者组 */
    public static final String FEED_FANOUT_GROUP = "feed-fanout-consumer";

    /** 点赞关系消息主题（顺序消息，key=userId） */
    public static final String LIKE_RELATION_TOPIC = "like-relation-topic";

    /** 点赞关系消费者组（顺序消费） */
    public static final String LIKE_RELATION_GROUP = "like-relation-consumer";

    /** 点赞计数延迟回写消息主题 */
    public static final String LIKE_COUNT_FLUSH_TOPIC = "like-count-flush-topic";

    /** 点赞计数延迟回写消费者组 */
    public static final String LIKE_COUNT_FLUSH_GROUP = "like-count-flush-consumer";

    /** 分发模式：写扩散（普通作者，发帖写入粉丝收件箱） */
    public static final int DELIVERY_MODE_PUSH = 0;

    /** 分发模式：读扩散（超大 V，发帖不写粉丝收件箱，读时拉取合并） */
    public static final int DELIVERY_MODE_PULL = 1;

    /** outbox 状态：PENDING 待投递 */
    public static final int OUTBOX_STATUS_PENDING = 0;

    /** outbox 状态：SENT 已投递消费中 */
    public static final int OUTBOX_STATUS_SENT = 1;

    /** outbox 状态：DONE 扇出完成 */
    public static final int OUTBOX_STATUS_DONE = 2;

    /** outbox 状态：FAILED 超过重试上限待人工/补偿 */
    public static final int OUTBOX_STATUS_FAILED = 3;
}
