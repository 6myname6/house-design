 package com.housedesign.common;

/**
 * 热点帖子缓存与缓存三防常量（C-14）。
 *
 * <p>集中管理 Redis 键前缀、RocketMQ 广播主题与消费组、命中层级、失效原因与热度权重，
 * 键名与消息契约见 specs/004-post-cache-hotspot/data-model.md 与 contracts/post-cache-api.md。</p>
 */
public final class PostCacheConstants {

    /** 工具类禁止实例化 */
    private PostCacheConstants() {
    }

    /** 帖子详情缓存键前缀：post:detail:{postId}（String JSON） */
    public static final String POST_DETAIL_PREFIX = "post:detail:";

    /** 防穿透空值缓存键前缀：post:null:{postId}（String "1"） */
    public static final String POST_NULL_PREFIX = "post:null:";

    /** 缓存重建互斥锁键前缀：post:rebuild:lock:{postId}（String instanceId:uuid） */
    public static final String POST_REBUILD_LOCK_PREFIX = "post:rebuild:lock:";

    /** 防穿透布隆过滤器位图键：post:bloom（Bitmap） */
    public static final String POST_BLOOM_KEY = "post:bloom";

    /** 热点排行榜键：post:hot:rank（ZSet，member=postId，score=窗口热度） */
    public static final String POST_HOT_RANK_KEY = "post:hot:rank";

    /** 空值缓存占位值 */
    public static final String NULL_MARKER = "1";

    /** 帖子缓存失效广播主题（RocketMQ 广播消息，多实例清理本地热点缓存） */
    public static final String CACHE_EVICT_TOPIC = "post-cache-evict-topic";

    /** 帖子缓存失效消费者组（BROADCASTING 模式） */
    public static final String CACHE_EVICT_GROUP = "post-cache-evict-consumer";

    /** 命中层级：本地热点缓存命中 */
    public static final String HIT_LOCAL = "LOCAL";

    /** 命中层级：Redis 详情缓存命中 */
    public static final String HIT_REDIS = "REDIS";

    /** 命中层级：空值缓存命中（防穿透拦截） */
    public static final String HIT_NULL = "NULL";

    /** 命中层级：布隆过滤器拦截 */
    public static final String HIT_BLOOM = "BLOOM";

    /** 命中层级：回源数据库成功并回填 */
    public static final String HIT_DB = "DB";

    /** 命中层级：Redis 异常/熔断降级命中本地热点缓存 */
    public static final String HIT_DEGRADE_LOCAL = "DEGRADE_LOCAL";

    /** 命中层级：Redis 异常/熔断降级回源数据库 */
    public static final String HIT_DEGRADE_DB = "DEGRADE_DB";

    /** 失效原因：删除帖子 */
    public static final String REASON_DELETE_POST = "DELETE_POST";

    /** 失效原因：发表顶层评论 */
    public static final String REASON_COMMENT_ADDED = "COMMENT_ADDED";

    /** 失效原因：回复评论 */
    public static final String REASON_COMMENT_REPLIED = "COMMENT_REPLIED";

    /** 失效原因：删除评论 */
    public static final String REASON_COMMENT_DELETED = "COMMENT_DELETED";

    /** 热度权重：帖子详情读取 */
    public static final int HOT_WEIGHT_READ = 1;

    /** 热度权重：帖子点赞成功 */
    public static final int HOT_WEIGHT_LIKE = 5;

    /** 热度权重：帖子评论/回复成功 */
    public static final int HOT_WEIGHT_COMMENT = 3;
}
