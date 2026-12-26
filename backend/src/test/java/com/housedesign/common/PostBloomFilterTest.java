package com.housedesign.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.housedesign.config.PostCacheProperties;

/**
 * 布隆过滤器单元测试（C-14）。
 *
 * <p>基于 Mockito 模拟 {@link StringRedisTemplate} 与 {@link RedisConnection}：
 * 捕获 SETBIT 位偏移验证多盐哈希分布，写入后判定必存在，Redis 异常时 fail-open 不拦截。</p>
 */
class PostBloomFilterTest {

    /** 被测布隆过滤器 */
    private PostBloomFilter bloomFilter;

    /** 模拟 Redis 连接：捕获位读写 */
    private RedisConnection connection;

    /** 模拟位图中已置 1 的位偏移集合 */
    private final Set<Long> setBits = new HashSet<>();

    /** 模拟管道收集的读结果（GETBIT 返回值按序出队） */
    private final List<Object> pipelineResults = new ArrayList<>();

    /** 捕获的 SETBIT 写偏移（验证多盐哈希分布） */
    private final List<Long> writtenOffsets = new ArrayList<>();

    /** Redis 故障开关：置 true 后管道操作统一抛异常，模拟 Redis 不可用 */
    private final AtomicBoolean redisBroken = new AtomicBoolean(false);

    /** 缓存配置：提供布隆位数与哈希次数默认值 */
    private final PostCacheProperties properties = new PostCacheProperties();

    /**
     * 构造模拟 Redis 行为：SETBIT 记录置位与写偏移，GETBIT 按位图状态返回并收集管道结果。
     */
    @BeforeEach
    void setUp() {
        connection = mock(RedisConnection.class);
        when(connection.setBit(any(byte[].class), anyLong(), anyBoolean())).thenAnswer(invocation -> {
            long offset = invocation.getArgument(1);
            boolean value = invocation.getArgument(2);
            writtenOffsets.add(offset);
            if (value) {
                setBits.add(offset);
            }
            return true;
        });
        when(connection.getBit(any(byte[].class), anyLong())).thenAnswer(invocation -> {
            long offset = invocation.getArgument(1);
            boolean present = setBits.contains(offset);
            pipelineResults.add(present);
            return present;
        });
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.executePipelined(any(RedisCallback.class))).thenAnswer(invocation -> {
            if (redisBroken.get()) {
                throw new RuntimeException("redis down");
            }
            RedisCallback<?> callback = invocation.getArgument(0);
            callback.doInRedis(connection);
            // 真实模板返回管道内各命令的结果；写批次忽略结果，读批次按 GETBIT 顺序返回
            List<Object> results = new ArrayList<>(pipelineResults);
            pipelineResults.clear();
            return results;
        });
        bloomFilter = new PostBloomFilter(redisTemplate, properties);
    }

    /**
     * 多盐哈希位分布：单次写入恰好写 bloom-hash-count 个位，且全部落在 [0, bloom-bits) 区间。
     */
    @Test
    void addWritesHashCountOffsetsWithinBitRange() {
        bloomFilter.add(42L);
        assertEquals(properties.getBloomHashCount(), writtenOffsets.size());
        for (long offset : writtenOffsets) {
            assertTrue(offset >= 0 && offset < properties.getBloomBits(),
                    "位偏移超出位图范围：" + offset);
        }
    }

    /**
     * 写入后必判存在：同一 postId 写入位图后 mightContain 返回 true（不允许假阴性）。
     */
    @Test
    void addedPostIdIsAlwaysDetected() {
        bloomFilter.rebuild(List.of()); // 空列表置就绪，不写位
        bloomFilter.add(42L);
        assertTrue(bloomFilter.mightContain(42L));
        assertTrue(bloomFilter.mightContain(42L));
    }

    /**
     * 未写入的 ID 在就绪状态下被拦截：位图中无对应位置 1 时返回 false（一定不存在）。
     */
    @Test
    void unknownPostIdIsInterceptedWhenReady() {
        bloomFilter.rebuild(List.of());
        assertFalse(bloomFilter.mightContain(999_999L));
    }

    /**
     * 未就绪（未完成全量重建）时不拦截：避免存量帖子被误判不存在。
     */
    @Test
    void notReadyAlwaysFailsOpen() {
        // 不调用 rebuild，位图未就绪
        assertTrue(bloomFilter.mightContain(12345L));
    }

    /**
     * Redis 读写异常 fail-open：判定异常返回 true 不拦截，写入异常不影响主流程。
     */
    @Test
    void redisExceptionFailsOpen() {
        // 先完成重建置就绪（空列表不触发管道操作）
        bloomFilter.rebuild(List.of());
        redisBroken.set(true);
        // 就绪状态下读异常仍 fail-open，不拦截
        assertTrue(bloomFilter.mightContain(1L));
        // 写异常内部吞掉不抛出
        bloomFilter.add(2L);
    }
}
