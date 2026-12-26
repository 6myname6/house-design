package com.housedesign.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

/**
 * 热点帖子缓存与缓存三防配置（C-14），绑定 application.yml 的 app.post-cache.* 配置项。
 *
 * <p>覆盖帖子详情缓存 TTL 与抖动、空值缓存、热点判定与本地缓存、热度上报周期、布隆过滤器、
 * 重建互斥锁以及 Redis 熔断与回源并发上限，均可通过环境变量覆盖。</p>
 */
@Component
@Getter
@Setter
@Slf4j
@ConfigurationProperties(prefix = "app.post-cache")
public class PostCacheProperties {

    /** 帖子详情缓存 `post:detail:{postId}` 基础 TTL（秒） */
    private int detailTtlSeconds = 1800;

    /** 帖子详情缓存 TTL 随机抖动上限（秒，取值 0..N，防同秒集中失效） */
    private int ttlJitterSeconds = 300;

    /** 防穿透空值缓存 `post:null:{postId}` 基础 TTL（秒） */
    private int nullTtlSeconds = 60;

    /** 空值缓存 TTL 随机抖动上限（秒） */
    private int nullJitterSeconds = 10;

    /** 热点判定 Top N */
    private int hotTopN = 100;

    /** 本地热点缓存容量上限 */
    private int hotLocalMaxSize = 500;

    /** 本地热点条目物理保留上限（秒，兜底清理） */
    private int hotLocalPhysicalTtlSeconds = 300;

    /** 本地热点条目逻辑过期时间（秒，过期后返回旧值并异步刷新） */
    private int hotLogicalTtlSeconds = 600;

    /** 热度上报与热点预热周期（毫秒） */
    private long hotRefreshIntervalMs = 30000L;

    /** 应用启动后首次预热延迟（毫秒，避免冷启动集中回源） */
    private long hotRefreshInitialDelayMs = 10000L;

    /** 本机热度计数批量上报周期（毫秒） */
    private long rankFlushIntervalMs = 10000L;

    /** 热点排行榜 `post:hot:rank` 保留的最大成员数 */
    private int rankMaxSize = 500;

    /** 热度周期性衰减系数（0-1] */
    private double rankDecayFactor = 0.9;

    /** 缓存重建互斥锁 TTL（毫秒） */
    private long rebuildLockTtlMs = 5000L;

    /** 未抢到互斥锁时的等待重读缓存时间（毫秒） */
    private long rebuildWaitMs = 100L;

    /** 布隆过滤器位图位数（默认 2^24 位，约 2MB） */
    private long bloomBits = 16777216L;

    /** 布隆过滤器哈希次数 */
    private int bloomHashCount = 3;

    /** Redis 不可用或熔断时回源数据库的最大并发数 */
    private int dbFallbackMaxConcurrency = 50;

    /** Redis 连续失败触发熔断的阈值 */
    private int redisCircuitFailureThreshold = 5;

    /** Redis 熔断打开窗口（秒，窗口结束后半开探测） */
    private int redisCircuitOpenSeconds = 30;

    /**
     * 启动时校验配置合法性，非法值直接失败避免运行期出现不可预期行为；可疑配置仅告警。
     */
    @PostConstruct
    public void validate() {
        requirePositive("detail-ttl-seconds", detailTtlSeconds);
        requireNonNegative("ttl-jitter-seconds", ttlJitterSeconds);
        requirePositive("null-ttl-seconds", nullTtlSeconds);
        requireNonNegative("null-jitter-seconds", nullJitterSeconds);
        requirePositive("hot-top-n", hotTopN);
        requirePositive("hot-local-max-size", hotLocalMaxSize);
        requirePositive("hot-local-physical-ttl-seconds", hotLocalPhysicalTtlSeconds);
        requirePositive("hot-logical-ttl-seconds", hotLogicalTtlSeconds);
        requirePositive("hot-refresh-interval-ms", hotRefreshIntervalMs);
        requireNonNegative("hot-refresh-initial-delay-ms", hotRefreshInitialDelayMs);
        requirePositive("rank-flush-interval-ms", rankFlushIntervalMs);
        requirePositive("rank-max-size", rankMaxSize);
        requirePositive("rebuild-lock-ttl-ms", rebuildLockTtlMs);
        requireNonNegative("rebuild-wait-ms", rebuildWaitMs);
        requirePositive("bloom-bits", bloomBits);
        requirePositive("bloom-hash-count", bloomHashCount);
        requirePositive("db-fallback-max-concurrency", dbFallbackMaxConcurrency);
        requirePositive("redis-circuit-failure-threshold", redisCircuitFailureThreshold);
        requirePositive("redis-circuit-open-seconds", redisCircuitOpenSeconds);
        if (rankDecayFactor <= 0 || rankDecayFactor > 1) {
            throw new IllegalArgumentException("app.post-cache.rank-decay-factor 必须在 (0, 1] 范围内，当前值："
                    + rankDecayFactor);
        }
        if (hotTopN > rankMaxSize) {
            throw new IllegalArgumentException("app.post-cache.hot-top-n（" + hotTopN
                    + "）不能大于 rank-max-size（" + rankMaxSize + "）");
        }
        if (hotRefreshIntervalMs >= hotLogicalTtlSeconds * 1000L) {
            log.warn("热点预热周期（{}ms）不小于本地条目逻辑过期时间（{}s），热点可能在请求路径上过期回源",
                    hotRefreshIntervalMs, hotLogicalTtlSeconds);
        }
    }

    /**
     * 校验配置项必须为正数。
     *
     * @param name 配置项名称（用于错误定位）
     * @param value 配置值
     */
    private void requirePositive(String name, long value) {
        if (value <= 0) {
            throw new IllegalArgumentException("app.post-cache." + name + " 必须大于 0，当前值：" + value);
        }
    }

    /**
     * 校验配置项必须为非负数。
     *
     * @param name 配置项名称（用于错误定位）
     * @param value 配置值
     */
    private void requireNonNegative(String name, long value) {
        if (value < 0) {
            throw new IllegalArgumentException("app.post-cache." + name + " 不能为负数，当前值：" + value);
        }
    }
}
