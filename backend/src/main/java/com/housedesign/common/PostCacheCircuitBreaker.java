package com.housedesign.common;

import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.housedesign.config.PostCacheProperties;

import lombok.extern.slf4j.Slf4j;

/**
 * 帖子缓存 Redis 访问熔断器（C-14）。
 *
 * <p>轻量三态状态机：CLOSED（正常放行，累计连续失败）→ 连续失败达到阈值 → OPEN（熔断窗口内直接拒绝访问 Redis）→
 * 窗口结束转 HALF_OPEN（同时仅放行一个探测请求）→ 探测成功回 CLOSED / 探测失败重新 OPEN。
 * 用于 Redis 故障时快速切换降级链路，避免请求线程长时间阻塞在 Redis 超时上。</p>
 */
@Component
@Slf4j
public class PostCacheCircuitBreaker {

    /** 熔断状态 */
    public enum State {
        /** 关闭：正常放行 Redis 访问并统计连续失败 */
        CLOSED,
        /** 打开：窗口内拒绝访问 Redis，直接走降级链路 */
        OPEN,
        /** 半开：窗口结束，放行单个探测请求判断 Redis 是否恢复 */
        HALF_OPEN
    }

    /** 缓存配置：连续失败阈值与熔断打开窗口 */
    private final PostCacheProperties properties;

    /** 时钟（毫秒），便于单元测试注入可控时间 */
    private final LongSupplier clock;

    /** 当前熔断状态（volatile 保证读取可见性，状态变更在同步块内） */
    private volatile State state = State.CLOSED;

    /** 连续失败次数（仅 CLOSED 状态累计，成功后清零） */
    private int consecutiveFailures = 0;

    /** 熔断打开窗口结束时间（毫秒时间戳） */
    private long openUntilMillis = 0L;

    /** 半开状态下是否已有探测请求在途 */
    private boolean probeInFlight = false;

    /**
     * Spring 注入构造器：使用系统时钟。
     *
     * @param properties 缓存配置
     */
    @Autowired
    public PostCacheCircuitBreaker(PostCacheProperties properties) {
        this(properties, System::currentTimeMillis);
    }

    /**
     * 测试用构造器：允许注入可控时钟。
     *
     * @param properties 缓存配置
     * @param clock 毫秒时钟
     */
    PostCacheCircuitBreaker(PostCacheProperties properties, LongSupplier clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 判断本次请求是否允许访问 Redis。
     *
     * <p>CLOSED 放行；OPEN 且未到窗口结束拒绝，窗口结束转 HALF_OPEN 并放行一个探测请求；
     * HALF_OPEN 下若已有探测在途则拒绝，避免恢复瞬间大量请求涌入。</p>
     *
     * @return true=允许访问 Redis；false=熔断中应走降级链路
     */
    public synchronized boolean allowRequest() {
        if (state == State.CLOSED) {
            return true;
        }
        if (state == State.OPEN) {
            if (clock.getAsLong() < openUntilMillis) {
                return false;
            }
            state = State.HALF_OPEN;
            probeInFlight = true;
            log.info("postCache circuit=HALF_OPEN 熔断窗口结束，放行探测请求");
            return true;
        }
        // HALF_OPEN：同时只允许一个探测请求
        if (probeInFlight) {
            return false;
        }
        probeInFlight = true;
        return true;
    }

    /**
     * 记录一次 Redis 访问成功：清零连续失败计数，若处于半开/打开则恢复为关闭。
     */
    public synchronized void recordSuccess() {
        consecutiveFailures = 0;
        probeInFlight = false;
        if (state != State.CLOSED) {
            state = State.CLOSED;
            log.info("postCache circuit=CLOSED Redis 访问恢复，熔断关闭");
        }
    }

    /**
     * 记录一次 Redis 访问失败：CLOSED 下累计达阈值则打开熔断；HALF_OPEN 探测失败则重新打开窗口。
     */
    public synchronized void recordFailure() {
        long now = clock.getAsLong();
        if (state == State.HALF_OPEN) {
            state = State.OPEN;
            openUntilMillis = now + properties.getRedisCircuitOpenSeconds() * 1000L;
            probeInFlight = false;
            log.warn("postCache circuit=OPEN 探测失败，重新进入熔断窗口：openSeconds={}",
                    properties.getRedisCircuitOpenSeconds());
            return;
        }
        if (state == State.CLOSED) {
            consecutiveFailures++;
            if (consecutiveFailures >= properties.getRedisCircuitFailureThreshold()) {
                state = State.OPEN;
                openUntilMillis = now + properties.getRedisCircuitOpenSeconds() * 1000L;
                log.warn("postCache circuit=OPEN 连续失败达阈值，熔断打开：failures={}, openSeconds={}",
                        consecutiveFailures, properties.getRedisCircuitOpenSeconds());
            }
        }
        // OPEN 状态下的额外失败不再重复计数与延长窗口
    }

    /**
     * 当前是否处于熔断打开状态（用于统计与日志）。
     *
     * @return true=OPEN
     */
    public boolean isOpen() {
        return state == State.OPEN;
    }

    /**
     * 获取当前熔断状态（用于单元测试与观测）。
     *
     * @return 当前状态
     */
    public State getState() {
        return state;
    }
}
