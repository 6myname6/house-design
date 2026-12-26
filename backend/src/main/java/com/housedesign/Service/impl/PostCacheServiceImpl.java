package com.housedesign.Service.impl;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.housedesign.Service.PostCacheService;
import com.housedesign.common.PostBloomFilter;
import com.housedesign.common.PostCacheConstants;
import com.housedesign.config.PostCacheProperties;
import com.housedesign.dto.cache.PostBaseCache;
import com.housedesign.dto.message.PostCacheEvictMessage;
import com.housedesign.entity.Post;
import com.housedesign.entity.User;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.UserMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 热点帖子缓存与缓存三防实现（C-14）。
 *
 * <p>读链路：本地热点缓存（US3 接入）→ 布隆过滤器（US2）→ Redis 详情缓存 → 空值缓存（US2）
 * → 互斥重建回源数据库并回填（带 TTL 抖动）。写路径在事务提交后删除详情/空值缓存并广播，
 * 通知全部实例移除本地热点条目。Redis 故障降级与熔断由 US4 集成。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PostCacheServiceImpl implements PostCacheService {

    /** Redis 字符串模板：读写详情缓存与空值缓存键 */
    private final StringRedisTemplate stringRedisTemplate;

    /** 缓存配置：TTL、抖动、热度与并发上限等 */
    private final PostCacheProperties postCacheProperties;

    /** Spring 注入的 ObjectMapper：与 MVC 响应共用同一套序列化，保证时间格式一致 */
    private final ObjectMapper objectMapper;

    /** 帖子 Mapper：缓存未命中时回源查询 */
    private final PostMapper postMapper;

    /** 用户 Mapper：回源时补查作者昵称与头像 */
    private final UserMapper userMapper;

    /** 布隆过滤器：详情读链路拦截一定不存在的帖子 ID */
    private final PostBloomFilter postBloomFilter;

    /** RocketMQ 模板：失效后广播通知各实例移除本地热点条目 */
    private final RocketMQTemplate rocketMQTemplate;

    /** 本机热度聚合：postId → 读/互动热度累加器，由定时任务批量上报后清零（US3） */
    private final ConcurrentHashMap<Long, LongAdder> hotCounts = new ConcurrentHashMap<>();

    /**
     * 获取帖子基础展示数据：布隆拦截 → Redis 详情缓存 → 空值缓存 → 回源数据库。
     *
     * <p>US2 穿透防护三层：一定不存在的 ID 被布隆拦截；回源确认不存在的 ID 写短时空值缓存，
     * 重复不存在 ID 第二次命中空值；本地热点缓存在 US3 接入链首，降级链路在 US4 集成。
     * 布隆读写异常一律 fail-open 不拦截。缓存 JSON 损坏时删除脏键并回源自愈。</p>
     *
     * @param postId 帖子 ID（调用方已保证为正数）
     * @return 帖子基础数据；帖子不存在时返回 null
     */
    @Override
    public PostBaseCache getBasePost(Long postId) {
        // 1. 布隆过滤器：一定不存在的 ID 直接返回，不进 Redis/DB（异常 fail-open 不拦截）
        if (!postBloomFilter.mightContain(postId)) {
            log.info("postCache hit={} postId={}", PostCacheConstants.HIT_BLOOM, postId);
            return null;
        }
        // 2. 读 Redis 详情缓存
        String key = PostCacheConstants.POST_DETAIL_PREFIX + postId;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (json != null) {
            try {
                PostBaseCache base = objectMapper.readValue(json, PostBaseCache.class);
                log.info("postCache hit={} postId={}", PostCacheConstants.HIT_REDIS, postId);
                return base;
            } catch (JsonProcessingException e) {
                // 缓存值损坏：删除脏键后回源重建，不影响读取
                log.warn("帖子详情缓存反序列化失败，删除脏键并回源：postId={}, error={}", postId, e.getMessage());
                stringRedisTemplate.delete(key);
            }
        }
        // 3. 空值缓存命中：帖子确认不存在，短时内不再回源 DB
        String nullFlag = stringRedisTemplate.opsForValue().get(PostCacheConstants.POST_NULL_PREFIX + postId);
        if (PostCacheConstants.NULL_MARKER.equals(nullFlag)) {
            log.info("postCache hit={} postId={}", PostCacheConstants.HIT_NULL, postId);
            return null;
        }
        // 4. 回源数据库（US3 在此前置本地热点缓存与互斥重建）
        return loadFromDb(postId);
    }

    /**
     * 回源数据库查询帖子基础数据：存在则回填详情缓存，不存在则写短时空值缓存（防穿透）。
     *
     * @param postId 帖子 ID
     * @return 帖子基础数据；帖子不存在时返回 null
     */
    private PostBaseCache loadFromDb(Long postId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            // 帖子不存在：写空值占位，TTL = 基础空值 TTL + 随机抖动，重复不存在 ID 短时命中空值
            fillNullCache(postId);
            return null;
        }
        // 补查作者昵称/头像，保证缓存命中与回源返回的作者信息一致
        User author = userMapper.selectById(post.getUserId());
        PostBaseCache base = new PostBaseCache(
                post.getId(),
                post.getUserId(),
                author == null ? null : author.getNickname(),
                author == null ? null : author.getAvatar(),
                post.getContent(),
                post.getImages(),
                post.getCreatedAt(),
                post.getCommentCount());
        fillDetailCache(postId, base);
        // 回源成功记录读热度，供热点识别定时上报（US3 消费聚合计数）
        recordHotRead(postId);
        log.info("postCache hit={} postId={}", PostCacheConstants.HIT_DB, postId);
        return base;
    }

    /**
     * 回填 Redis 详情缓存：TTL = 基础 TTL + 随机抖动，防止大量 key 同一秒集中过期（雪崩防护）。
     *
     * <p>回填为尽力而为：序列化或写入失败仅告警，不影响本次读取返回。</p>
     *
     * @param postId 帖子 ID
     * @param base   待回填的基础数据
     */
    private void fillDetailCache(Long postId, PostBaseCache base) {
        try {
            String json = objectMapper.writeValueAsString(base);
            long ttlSeconds = postCacheProperties.getDetailTtlSeconds()
                    + ThreadLocalRandom.current().nextInt(postCacheProperties.getTtlJitterSeconds() + 1);
            stringRedisTemplate.opsForValue().set(
                    PostCacheConstants.POST_DETAIL_PREFIX + postId, json, ttlSeconds, TimeUnit.SECONDS);
        } catch (JsonProcessingException e) {
            log.warn("帖子详情缓存序列化失败，跳过回填：postId={}, error={}", postId, e.getMessage());
        } catch (RuntimeException e) {
            // Redis 写入异常：告警后继续返回本次回源结果（US4 接入熔断计数）
            log.warn("帖子详情缓存回填失败：postId={}, error={}", postId, e.getMessage());
        }
    }

    /**
     * 回源确认帖子不存在后写入空值占位缓存（防穿透）。
     *
     * <p>TTL = 空值基础 TTL + 随机抖动，短时屏蔽重复不存在 ID 对数据库的冲击；
     * 写入失败仅告警，不影响本次返回 null。删帖失效路径会一并删除该键。</p>
     *
     * @param postId 帖子 ID
     */
    private void fillNullCache(Long postId) {
        try {
            long ttlSeconds = postCacheProperties.getNullTtlSeconds()
                    + ThreadLocalRandom.current().nextInt(postCacheProperties.getNullJitterSeconds() + 1);
            stringRedisTemplate.opsForValue().set(
                    PostCacheConstants.POST_NULL_PREFIX + postId,
                    PostCacheConstants.NULL_MARKER, ttlSeconds, TimeUnit.SECONDS);
        } catch (RuntimeException e) {
            log.warn("帖子空值缓存写入失败：postId={}, error={}", postId, e.getMessage());
        }
    }

    /**
     * 在数据库事务提交后失效帖子详情缓存；无事务时立即执行。
     *
     * <p>动作：删除 Redis 详情键与空值键 → 移除本机本地热点条目 → 广播通知全部实例移除本地条目。
     * 删除与广播失败仅告警，不影响主写流程（由预热周期与本地物理 TTL 兜底）。</p>
     *
     * @param postId 帖子 ID
     * @param reason 失效原因（DELETE_POST / COMMENT_ADDED / COMMENT_REPLIED / COMMENT_DELETED）
     */
    @Override
    public void evictAfterCommit(Long postId, String reason) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // 事务内注册提交后回调，避免缓存先于事务提交被删、旧值被并发读回填
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doEvict(postId, reason);
                }
            });
        } else {
            doEvict(postId, reason);
        }
    }

    /**
     * 执行缓存失效：删 Redis 键、移除本机本地条目并发送失效广播。
     *
     * @param postId 帖子 ID
     * @param reason 失效原因
     */
    private void doEvict(Long postId, String reason) {
        try {
            // 详情键与空值键一并删除：避免旧详情残留，也避免空值占位挡住重建后的正常读取
            stringRedisTemplate.delete(PostCacheConstants.POST_DETAIL_PREFIX + postId);
            stringRedisTemplate.delete(PostCacheConstants.POST_NULL_PREFIX + postId);
        } catch (RuntimeException e) {
            log.warn("帖子缓存删除失败（由预热周期兜底）：postId={}, reason={}, error={}",
                    postId, reason, e.getMessage());
        }
        // 移除本机本地热点条目（US3 实现本地缓存后生效）
        removeLocalHot(postId);
        try {
            // 广播通知其余实例移除本地热点条目；发送失败仅告警
            rocketMQTemplate.syncSend(PostCacheConstants.CACHE_EVICT_TOPIC,
                    new PostCacheEvictMessage(postId, reason, System.currentTimeMillis()));
        } catch (Exception e) {
            log.warn("帖子缓存失效广播发送失败：postId={}, reason={}, error={}",
                    postId, reason, e.getMessage());
        }
        log.info("postCache evict postId={} reason={}", postId, reason);
    }

    /**
     * 将新发布帖子 ID 写入防穿透布隆过滤器（内部 fail-open，失败仅告警不影响发帖）。
     *
     * @param postId 新帖子 ID
     */
    @Override
    public void addToBloom(Long postId) {
        postBloomFilter.add(postId);
    }

    /**
     * 记录一次帖子详情读热度到本机聚合器（US3 由定时任务批量上报后清零）。
     *
     * @param postId 帖子 ID
     */
    @Override
    public void recordHotRead(Long postId) {
        if (postId == null) {
            return;
        }
        hotCounts.computeIfAbsent(postId, id -> new LongAdder()).increment();
    }

    /**
     * 记录一次帖子互动热度到本机聚合器（US3 接入点赞/评论调用点与批量上报）。
     *
     * @param postId 帖子 ID
     * @param weight 热度权重（点赞 5、评论/回复 3）
     */
    @Override
    public void recordHotInteraction(Long postId, int weight) {
        if (postId == null) {
            return;
        }
        hotCounts.computeIfAbsent(postId, id -> new LongAdder()).add(weight);
    }

    /**
     * 移除本机本地热点缓存中的指定帖子条目。
     *
     * <p>US1 占位：本地热点缓存在 US3 实现，届时本方法从有界 Map 中删除条目；
     * 广播消费端与写失效路径已按接口调用到位。</p>
     *
     * @param postId 帖子 ID
     */
    @Override
    public void removeLocalHot(Long postId) {
        // US3 接入本地热点缓存后实现条目移除
    }
}
