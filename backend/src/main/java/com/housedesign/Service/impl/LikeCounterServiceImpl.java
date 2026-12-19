package com.housedesign.Service.impl;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.housedesign.Service.LikeCounterService;
import com.housedesign.Service.NotificationService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.dto.message.LikeCountFlushMessage;
import com.housedesign.dto.message.LikeRelationMessage;
import com.housedesign.dto.response.LikeResult;
import com.housedesign.entity.Post;
import com.housedesign.entity.PostLike;
import com.housedesign.mapper.PostLikeMapper;
import com.housedesign.mapper.PostMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 帖子点赞计数服务实现（C-13）：Redis Lua 原子切换 + 顺序消息落库 + 延迟消息回写。
 *
 * <p>缓存键：like:user:{userId}（用户已赞集合）、like:count:{postId}（实时计数）、
 * like:version:{postId}（变更版本）、like:hot（对账热帖）、like:flush:scheduled:{postId}（回写防抖标记）。
 * 缓存缺失时由数据库回源；消息发送失败时降级同步写库，全部失败则反向回滚缓存并抛 503。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LikeCounterServiceImpl implements LikeCounterService {

    /** 帖子 Mapper：校验帖子存在、回源 like_count 基数。 */
    private final PostMapper postMapper;
    /** 点赞关系 Mapper：顺序消息降级落库与 like:user 缓存回填。 */
    private final PostLikeMapper postLikeMapper;
    /** Redis 模板：点赞集合、计数、版本号、热帖与防抖标记。 */
    private final StringRedisTemplate stringRedisTemplate;
    /** RocketMQ 模板：顺序关系消息与延迟回写消息。 */
    private final RocketMQTemplate rocketMQTemplate;
    /** Feed 配置：延迟回写级别等配置项。 */
    private final FeedProperties feedProperties;
    /** 编程式事务模板：Redis 不可用时在事务内同步切换 t_post_like 与 t_post.like_count。 */
    private final TransactionTemplate transactionTemplate;
    /** 站内通知服务：点赞成功（liked=true）时写入互动消息（内部 best-effort，不影响点赞主流程）。 */
    private final NotificationService notificationService;

    /** 用户点赞集合已加载哨兵成员：区分「缓存已加载且为空」与「缓存缺失」。 */
    private static final String LOADED_SENTINEL = "0";

    /** 点赞关系顺序消息最大尝试次数（首次发送 + 2 次重试）。 */
    private static final int RELATION_SEND_ATTEMPTS = 3;

    /** RocketMQ 延迟级别 1..18 对应的延迟秒数，用于计算防抖标记 TTL。 */
    private static final long[] DELAY_LEVEL_SECONDS = {
            1, 5, 10, 30, 60, 120, 180, 240, 300, 360, 420, 480, 540, 600, 1200, 1800, 3600, 7200
    };

    /** 防抖标记 TTL 在延迟时长基础上的缓冲秒数。 */
    private static final long FLUSH_MARKER_BUFFER_SECONDS = 5;

    /** RocketMQ 同步发送超时时间（毫秒）。 */
    private static final long SEND_TIMEOUT_MS = 3000;

    /** 点赞原子切换 Lua 脚本：原子切换 like:user / like:count，递增版本并写热帖，返回 [liked, count, version]。 */
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> LIKE_TOGGLE_SCRIPT = new DefaultRedisScript<>();

    static {
        LIKE_TOGGLE_SCRIPT.setLocation(new ClassPathResource("scripts/like_toggle.lua"));
        LIKE_TOGGLE_SCRIPT.setResultType(List.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LikeResult toggleLike(Long postId) {
        Long userId = UserContext.getUserId();
        log.info("帖子点赞切换：postId={}, userId={}", postId, userId);
        LikeResult result;
        try {
            result = toggleLikeByCache(postId, userId);
        } catch (DataAccessException e) {
            // Redis 不可用：降级为旧同步事务链路，保证点赞功能仍可用
            log.warn("点赞缓存链路异常，降级同步写库：postId={}, userId={}, error={}",
                    postId, userId, e.getMessage());
            result = toggleLikeInDb(postId, userId);
        }
        // 仅点赞成功（liked=true）写入互动消息：缓存链路与降级链路统一在此覆盖，取消点赞不通知
        if (result.isLiked()) {
            notificationService.notifyPostLiked(postId, userId);
        }
        return result;
    }

    /**
     * 缓存主链路：Lua 原子切换实时计数并经 MQ 异步落库/延迟回写。
     *
     * @param postId 帖子 ID
     * @param userId 点赞用户 ID
     * @return 实时点赞数与切换后的点赞状态
     */
    private LikeResult toggleLikeByCache(Long postId, Long userId) {
        // 1. 校验帖子存在，不存在统一返回 404
        Post post = postMapper.selectById(postId);
        if (post == null) {
            log.warn("帖子点赞失败-帖子不存在：postId={}, userId={}", postId, userId);
            throw new BusinessException(404, "点赞帖子不存在或已被删除");
        }
        // 2. 确保用户已赞集合已加载：缺失时按 t_post_like 全量回填并写入哨兵标记
        ensureLikeUserLoaded(userId);
        // 3. 执行 Lua 原子切换：返回 [liked, count, version]
        long nowMillis = System.currentTimeMillis();
        int initCount = post.getLikeCount() == null ? 0 : post.getLikeCount();
        List<?> result = executeToggleLua(userId, postId, initCount, nowMillis);
        if (result == null || result.size() < 3) {
            log.error("点赞 Lua 脚本返回异常：postId={}, userId={}, result={}", postId, userId, result);
            throw new BusinessException(503, "服务繁忙，请稍后重试");
        }
        boolean liked = ((Number) result.get(0)).longValue() == 1L;
        int likeCount = ((Number) result.get(1)).intValue();
        long version = ((Number) result.get(2)).longValue();
        // 4. 点赞关系经顺序消息落库：重试 2 次后降级同步写库，仍失败则回滚缓存并返回 503
        LikeRelationMessage relationMessage = new LikeRelationMessage(postId, userId, liked, version, nowMillis);
        if (!persistRelation(relationMessage)) {
            rollbackToggle(userId, postId, initCount, nowMillis);
            log.error("点赞关系落库失败，已回滚缓存：postId={}, userId={}, liked={}", postId, userId, liked);
            throw new BusinessException(503, "服务繁忙，请稍后重试");
        }
        // 5. 调度计数延迟回写（失败不阻塞主流程，由定时对账兜底）
        scheduleCountFlush(postId, version);
        log.info("帖子点赞切换成功：postId={}, userId={}, liked={}, likeCount={}, version={}",
                postId, userId, liked, likeCount, version);
        return new LikeResult(likeCount, liked);
    }

    /**
     * Redis 不可用时的降级链路：在数据库事务内同步写 t_post_like 并原子增减 t_post.like_count。
     *
     * @param postId 帖子 ID
     * @param userId 点赞用户 ID
     * @return 数据库口径的点赞数与切换后的点赞状态
     * @throws BusinessException 帖子不存在返回 404；数据库也失败返回 503
     */
    private LikeResult toggleLikeInDb(Long postId, Long userId) {
        try {
            LikeResult result = transactionTemplate.execute(status -> doToggleLikeInDb(postId, userId));
            if (result == null) {
                throw new BusinessException(503, "服务繁忙，请稍后重试");
            }
            log.warn("点赞已降级同步落库：postId={}, userId={}, liked={}, likeCount={}",
                    postId, userId, result.isLiked(), result.getLikeCount());
            return result;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("点赞同步降级落库失败：postId={}, userId={}", postId, userId, e);
            throw new BusinessException(503, "服务繁忙，请稍后重试");
        }
    }

    /**
     * 在事务内执行同步点赞切换：已赞则删关系并原子减计数，未赞则插入关系并原子加计数。
     *
     * @param postId 帖子 ID
     * @param userId 点赞用户 ID
     * @return 数据库口径的点赞数与切换后的点赞状态
     */
    private LikeResult doToggleLikeInDb(Long postId, Long userId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            log.warn("点赞失败-帖子不存在：postId={}, userId={}", postId, userId);
            throw new BusinessException(404, "点赞帖子不存在或已被删除");
        }
        PostLike existing = postLikeMapper.selectOne(new LambdaQueryWrapper<PostLike>()
                .eq(PostLike::getPostId, postId)
                .eq(PostLike::getUserId, userId));
        if (existing == null) {
            PostLike like = new PostLike();
            like.setPostId(postId);
            like.setUserId(userId);
            try {
                postLikeMapper.insert(like);
                // 原子加计数，与评论计数同模式；唯一索引兜底并发重复
                postMapper.update(null, new LambdaUpdateWrapper<Post>()
                        .eq(Post::getId, postId)
                        .setSql("like_count = like_count + 1"));
            } catch (DuplicateKeyException e) {
                log.warn("帖子点赞并发幂等：postId={}, userId={}", postId, userId);
            }
            return new LikeResult(Math.toIntExact(postLikeMapper.countByPostId(postId)), true);
        }
        postLikeMapper.deleteByPostAndUser(postId, userId);
        // 原子减计数，GREATEST 兜底防止脏数据减成负数
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postId)
                .setSql("like_count = GREATEST(like_count - 1, 0)"));
        return new LikeResult(Math.toIntExact(postLikeMapper.countByPostId(postId)), false);
    }

    /**
     * 确保用户已点赞集合缓存存在：键缺失时按 t_post_like 全量回填，并写入哨兵成员表示已加载。
     *
     * @param userId 用户 ID
     */
    private void ensureLikeUserLoaded(Long userId) {
        String key = FeedConstants.LIKE_USER_PREFIX + userId;
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
            return;
        }
        List<Long> likedPostIds = postLikeMapper.selectPostIdsByUserId(userId);
        String[] members = new String[likedPostIds.size() + 1];
        for (int i = 0; i < likedPostIds.size(); i++) {
            members[i] = String.valueOf(likedPostIds.get(i));
        }
        members[likedPostIds.size()] = LOADED_SENTINEL;
        stringRedisTemplate.opsForSet().add(key, members);
        log.info("回填用户点赞集合缓存：userId={}, count={}", userId, likedPostIds.size());
    }

    /**
     * 执行点赞原子切换 Lua 脚本。
     *
     * @param userId 用户 ID
     * @param postId 帖子 ID
     * @param initCount 计数键缺失时的回填值（来自 t_post.like_count）
     * @param nowMillis 当前毫秒时间戳（作为 like:hot 的 score）
     * @return Lua 返回的 [liked, count, version] 列表
     */
    private List<?> executeToggleLua(Long userId, Long postId, int initCount, long nowMillis) {
        return stringRedisTemplate.execute(
                LIKE_TOGGLE_SCRIPT,
                List.of(FeedConstants.LIKE_USER_PREFIX + userId,
                        FeedConstants.LIKE_COUNT_PREFIX + postId,
                        FeedConstants.LIKE_VERSION_PREFIX + postId,
                        FeedConstants.LIKE_HOT_KEY),
                String.valueOf(postId),
                String.valueOf(initCount),
                String.valueOf(nowMillis));
    }

    /**
     * 发送点赞关系顺序消息；失败重试 2 次后降级同步幂等写库。
     *
     * @param message 点赞关系消息
     * @return 消息发送成功或同步降级写库成功返回 true；均失败返回 false
     */
    private boolean persistRelation(LikeRelationMessage message) {
        for (int attempt = 1; attempt <= RELATION_SEND_ATTEMPTS; attempt++) {
            try {
                rocketMQTemplate.syncSendOrderly(FeedConstants.LIKE_RELATION_TOPIC,
                        message, String.valueOf(message.getUserId()));
                return true;
            } catch (Exception e) {
                log.warn("点赞关系顺序消息发送失败：postId={}, userId={}, attempt={}",
                        message.getPostId(), message.getUserId(), attempt, e);
            }
        }
        // 消息不可用时降级同步写库：INSERT IGNORE / DELETE 幂等
        try {
            if (Boolean.TRUE.equals(message.getLiked())) {
                postLikeMapper.insertIgnore(message.getPostId(), message.getUserId());
            } else {
                postLikeMapper.deleteByPostAndUser(message.getPostId(), message.getUserId());
            }
            log.warn("点赞关系消息发送失败，已同步降级落库：postId={}, userId={}, liked={}",
                    message.getPostId(), message.getUserId(), message.getLiked());
            return true;
        } catch (Exception e) {
            log.error("点赞关系同步降级落库失败：postId={}, userId={}",
                    message.getPostId(), message.getUserId(), e);
            return false;
        }
    }

    /**
     * 反向执行 Lua 脚本回滚本次点赞切换（计数与点赞集合恢复切换前状态）。
     *
     * @param userId 用户 ID
     * @param postId 帖子 ID
     * @param initCount 计数键缺失时的回填值
     * @param nowMillis 操作毫秒时间戳
     */
    private void rollbackToggle(Long userId, Long postId, int initCount, long nowMillis) {
        try {
            executeToggleLua(userId, postId, initCount, nowMillis);
        } catch (Exception e) {
            log.error("点赞缓存反向回滚失败：postId={}, userId={}", postId, userId, e);
        }
    }

    /**
     * 调度点赞计数延迟回写：防抖标记 SET NX 成功时发送延迟消息，窗口内多次点赞合并为一次回写。
     *
     * @param postId 帖子 ID
     * @param version 调度时的计数版本号
     */
    private void scheduleCountFlush(Long postId, long version) {
        int delayLevel = Math.max(1, Math.min(feedProperties.getLikeFlushDelayLevel(), DELAY_LEVEL_SECONDS.length));
        long markerTtlSeconds = DELAY_LEVEL_SECONDS[delayLevel - 1] + FLUSH_MARKER_BUFFER_SECONDS;
        String markerKey = FeedConstants.LIKE_FLUSH_SCHEDULED_PREFIX + postId;
        Boolean first;
        try {
            first = stringRedisTemplate.opsForValue()
                    .setIfAbsent(markerKey, "1", Duration.ofSeconds(markerTtlSeconds));
        } catch (Exception e) {
            // 防抖标记写入失败不影响点赞主流程，计数最终由定时对账兜底
            log.warn("点赞计数回写防抖标记写入失败：postId={}, version={}", postId, version, e);
            return;
        }
        if (!Boolean.TRUE.equals(first)) {
            return;
        }
        try {
            Message<LikeCountFlushMessage> mqMessage = MessageBuilder
                    .withPayload(new LikeCountFlushMessage(postId, version))
                    .build();
            rocketMQTemplate.syncSend(FeedConstants.LIKE_COUNT_FLUSH_TOPIC, mqMessage, SEND_TIMEOUT_MS, delayLevel);
        } catch (Exception e) {
            // 发送失败释放防抖标记，允许下次点赞重新调度；最终由定时对账兜底
            stringRedisTemplate.delete(markerKey);
            log.warn("点赞计数回写延迟消息发送失败：postId={}, version={}", postId, version, e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<Long, Integer> getLikeCounts(List<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) {
            return Map.of();
        }
        List<Long> distinctIds = postIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        try {
            // 1. 批量读取 Redis 实时计数
            List<String> keys = distinctIds.stream().map(id -> FeedConstants.LIKE_COUNT_PREFIX + id).toList();
            List<String> values = stringRedisTemplate.opsForValue().multiGet(keys);
            Map<Long, Integer> counts = new HashMap<>();
            List<Long> missingIds = new ArrayList<>();
            for (int i = 0; i < distinctIds.size(); i++) {
                Long postId = distinctIds.get(i);
                String raw = values == null ? null : values.get(i);
                if (raw != null) {
                    try {
                        counts.put(postId, Integer.parseInt(raw));
                        continue;
                    } catch (NumberFormatException e) {
                        log.warn("点赞计数缓存值非法，回源数据库：postId={}, value={}", postId, raw);
                    }
                }
                missingIds.add(postId);
            }
            // 2. 缺失项回源 t_post.like_count，并用 SETNX 回填避免覆盖并发 INCR 的新值
            if (!missingIds.isEmpty()) {
                for (Post post : postMapper.selectBatchIds(missingIds)) {
                    int likeCount = post.getLikeCount() == null ? 0 : post.getLikeCount();
                    counts.put(post.getId(), likeCount);
                    stringRedisTemplate.opsForValue()
                            .setIfAbsent(FeedConstants.LIKE_COUNT_PREFIX + post.getId(), String.valueOf(likeCount));
                }
            }
            return counts;
        } catch (DataAccessException e) {
            // Redis 不可用：降级直接读取 t_post.like_count，保证列表/详情可展示
            log.warn("读取点赞计数缓存异常，降级数据库：postIds={}, error={}", distinctIds, e.getMessage());
            Map<Long, Integer> counts = new HashMap<>();
            for (Post post : postMapper.selectBatchIds(distinctIds)) {
                counts.put(post.getId(), post.getLikeCount() == null ? 0 : post.getLikeCount());
            }
            return counts;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Set<Long> getLikedPostIds(Long userId, List<Long> postIds) {
        if (userId == null || postIds == null || postIds.isEmpty()) {
            return Set.of();
        }
        List<Long> distinctIds = postIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinctIds.isEmpty()) {
            return Set.of();
        }
        try {
            ensureLikeUserLoaded(userId);
            Object[] members = distinctIds.stream().map(String::valueOf).toArray();
            Map<Object, Boolean> memberMap = stringRedisTemplate.opsForSet()
                    .isMember(FeedConstants.LIKE_USER_PREFIX + userId, members);
            Set<Long> likedPostIds = new HashSet<>();
            if (memberMap != null) {
                memberMap.forEach((member, isMember) -> {
                    if (Boolean.TRUE.equals(isMember) && member != null) {
                        likedPostIds.add(Long.valueOf(String.valueOf(member)));
                    }
                });
            }
            return likedPostIds;
        } catch (DataAccessException e) {
            // Redis 不可用：降级直接按 t_post_like 查询当前用户点赞态
            log.warn("读取用户点赞集合缓存异常，降级数据库：userId={}, error={}", userId, e.getMessage());
            return postLikeMapper.selectList(new LambdaQueryWrapper<PostLike>()
                            .select(PostLike::getPostId)
                            .eq(PostLike::getUserId, userId)
                            .in(PostLike::getPostId, distinctIds))
                    .stream()
                    .map(PostLike::getPostId)
                    .collect(Collectors.toSet());
        }
    }
}
