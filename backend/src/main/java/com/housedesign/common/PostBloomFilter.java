package com.housedesign.common;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.housedesign.config.PostCacheProperties;

import cn.hutool.core.util.HashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 帖子防穿透布隆过滤器（C-14）。
 *
 * <p>基于 Redis Bitmap（键 {@code post:bloom}）与 Hutool MurmurHash 多盐哈希实现：
 * 发帖成功后写入、应用启动时从 {@code t_post} 分批重建、删帖不摘位（允许假阳性，不允许假阴性）。
 * 读写异常或重建未完成时一律 fail-open（{@link #mightContain(Long)} 返回 true），避免防穿透组件故障导致正常读误判 404。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PostBloomFilter {

    /** Redis 字符串模板：执行 Bitmap SETBIT/GETBIT 管道操作 */
    private final StringRedisTemplate stringRedisTemplate;

    /** 缓存配置：布隆位数与哈希次数 */
    private final PostCacheProperties properties;

    /** 布隆位图键字节数组（桶操作复用，避免重复编码） */
    private static final byte[] BLOOM_KEY_BYTES = PostCacheConstants.POST_BLOOM_KEY.getBytes(StandardCharsets.UTF_8);

    /** 重建批大小：降低单次管道命令数量，避免阻塞 Redis */
    private static final int REBUILD_BATCH_SIZE = 1000;

    /** 位图是否已完成一次全量重建：未就绪时不做拦截，防止漏建导致已存在帖子被误判不存在 */
    private volatile boolean ready = false;

    /**
     * 将帖子 ID 写入布隆过滤器；异常时仅告警不抛出，不影响发帖主流程。
     *
     * @param postId 帖子 ID
     */
    public void add(Long postId) {
        if (postId == null) {
            return;
        }
        try {
            writeBits(List.of(postId));
        } catch (RuntimeException e) {
            log.warn("布隆过滤器写入失败，已忽略（fail-open）：postId={}, error={}", postId, e.getMessage());
        }
    }

    /**
     * 判断帖子 ID 是否可能存在。
     *
     * <p>位图未就绪、判定读写异常或结果异常时均返回 true（fail-open），仅当明确存在某一位为 0 时返回 false。</p>
     *
     * @param postId 帖子 ID
     * @return false=一定不存在；true=可能存在或无法判定
     */
    public boolean mightContain(Long postId) {
        if (postId == null) {
            return false;
        }
        if (!ready) {
            return true;
        }
        long[] offsets = hashOffsets(postId);
        try {
            List<Object> results = stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
                for (long offset : offsets) {
                    connection.getBit(BLOOM_KEY_BYTES, offset);
                }
                return null;
            });
            if (results == null || results.size() < offsets.length) {
                log.warn("布隆过滤器查询结果异常，跳过拦截（fail-open）：postId={}", postId);
                return true;
            }
            boolean undetermined = false;
            for (Object value : results) {
                if (Boolean.FALSE.equals(value)) {
                    return false;
                }
                if (!Boolean.TRUE.equals(value)) {
                    undetermined = true;
                }
            }
            if (undetermined) {
                log.warn("布隆过滤器查询返回未知状态，跳过拦截（fail-open）：postId={}", postId);
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("布隆过滤器查询失败，跳过拦截（fail-open）：postId={}, error={}", postId, e.getMessage());
            return true;
        }
    }

    /**
     * 从现存帖子 ID 列表全量重建布隆位图（分批管道写入，幂等）。
     *
     * <p>任一批次失败则保持未就绪状态（后续读不做布隆拦截）并告警；全部成功后才置为就绪。</p>
     *
     * @param postIds 现存帖子 ID 列表（来自 t_post）
     */
    public void rebuild(List<Long> postIds) {
        try {
            if (postIds != null && !postIds.isEmpty()) {
                for (int from = 0; from < postIds.size(); from += REBUILD_BATCH_SIZE) {
                    int to = Math.min(from + REBUILD_BATCH_SIZE, postIds.size());
                    writeBits(postIds.subList(from, to));
                }
            }
            ready = true;
            log.info("布隆过滤器重建完成：postCount={}, bits={}, hashCount={}",
                    postIds == null ? 0 : postIds.size(), properties.getBloomBits(), properties.getBloomHashCount());
        } catch (RuntimeException e) {
            ready = false;
            log.warn("布隆过滤器重建失败，已禁用布隆拦截（fail-open）：error={}", e.getMessage());
        }
    }

    /**
     * 布隆过滤器是否已就绪（完成过一次全量重建）。
     *
     * @return true=已就绪可拦截
     */
    public boolean isReady() {
        return ready;
    }

    /**
     * 批量将帖子 ID 写入位图（单次管道）。
     *
     * @param batch 帖子 ID 批次
     */
    private void writeBits(List<Long> batch) {
        stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (Long postId : batch) {
                if (postId == null) {
                    continue;
                }
                for (long offset : hashOffsets(postId)) {
                    connection.setBit(BLOOM_KEY_BYTES, offset, true);
                }
            }
            return null;
        });
    }

    /**
     * 计算帖子 ID 对应的多个位偏移：对 {@code i:postId} 做 MurmurHash64 后对位数取模。
     *
     * @param postId 帖子 ID
     * @return 长度等于 bloom-hash-count 的位偏移数组
     */
    private long[] hashOffsets(Long postId) {
        int hashCount = Math.max(1, properties.getBloomHashCount());
        long bits = Math.max(1L, properties.getBloomBits());
        long[] offsets = new long[hashCount];
        for (int i = 0; i < hashCount; i++) {
            byte[] data = (i + ":" + postId).getBytes(StandardCharsets.UTF_8);
            offsets[i] = Math.floorMod(HashUtil.murmur64(data), bits);
        }
        return offsets;
    }
}
