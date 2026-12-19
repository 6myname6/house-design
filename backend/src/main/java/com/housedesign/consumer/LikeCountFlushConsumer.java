package com.housedesign.consumer;

import java.util.List;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.dto.message.LikeCountFlushMessage;
import com.housedesign.entity.Post;
import com.housedesign.mapper.PostMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 点赞计数延迟回写消费者（C-13）。
 *
 * <p>消费 like-count-flush-topic 延迟消息，读取 Redis 最新版本号与实时计数，将计数绝对写回
 * t_post.like_count；随后通过版本校验脚本释放防抖标记，若回写期间又发生点赞则保留标记并重排延迟消息。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
@RocketMQMessageListener(topic = FeedConstants.LIKE_COUNT_FLUSH_TOPIC,
        consumerGroup = FeedConstants.LIKE_COUNT_FLUSH_GROUP)
public class LikeCountFlushConsumer implements RocketMQListener<LikeCountFlushMessage> {

    /** 帖子 Mapper：计数绝对写回与帖子存在性回源。 */
    private final PostMapper postMapper;
    /** Redis 模板：读取最新版本号与计数、操作防抖标记。 */
    private final StringRedisTemplate stringRedisTemplate;
    /** RocketMQ 模板：回写期间版本变化时重排延迟消息。 */
    private final RocketMQTemplate rocketMQTemplate;
    /** Feed 配置：延迟回写级别。 */
    private final FeedProperties feedProperties;

    /** 防抖标记释放脚本：版本未变化返回 1 并 DEL 标记，版本已变化返回 0。 */
    private static final DefaultRedisScript<Long> LIKE_FLUSH_RELEASE_SCRIPT = new DefaultRedisScript<>();

    static {
        LIKE_FLUSH_RELEASE_SCRIPT.setLocation(new ClassPathResource("scripts/like_flush_release.lua"));
        LIKE_FLUSH_RELEASE_SCRIPT.setResultType(Long.class);
    }

    /** RocketMQ 同步发送超时时间（毫秒）。 */
    private static final long SEND_TIMEOUT_MS = 3000;

    /** RocketMQ 最大延迟级别。 */
    private static final int MAX_DELAY_LEVEL = 18;

    /**
     * 消费计数回写消息：绝对写回 t_post.like_count 并按版本决定释放标记或重排消息。
     *
     * @param message 计数回写延迟消息体
     */
    @Override
    public void onMessage(LikeCountFlushMessage message) {
        if (message == null || message.getPostId() == null) {
            log.warn("忽略非法点赞计数回写消息：{}", message);
            return;
        }
        Long postId = message.getPostId();
        String versionKey = FeedConstants.LIKE_VERSION_PREFIX + postId;
        String countKey = FeedConstants.LIKE_COUNT_PREFIX + postId;
        String markerKey = FeedConstants.LIKE_FLUSH_SCHEDULED_PREFIX + postId;
        String latestVersion = stringRedisTemplate.opsForValue().get(versionKey);
        String countStr = stringRedisTemplate.opsForValue().get(countKey);
        // 1. 读取最新计数：缓存缺失或脏值时回源 t_post.like_count
        Integer cachedCount = null;
        if (countStr != null) {
            try {
                cachedCount = Integer.parseInt(countStr);
            } catch (NumberFormatException e) {
                log.warn("点赞计数缓存值非法，回源数据库：postId={}, value={}", postId, countStr);
            }
        }
        int latestCount;
        if (cachedCount != null) {
            latestCount = cachedCount;
        } else {
            Post post = postMapper.selectById(postId);
            if (post == null) {
                stringRedisTemplate.delete(markerKey);
                log.info("点赞计数回写跳过-帖子不存在：postId={}", postId);
                return;
            }
            latestCount = post.getLikeCount() == null ? 0 : post.getLikeCount();
            stringRedisTemplate.opsForValue().setIfAbsent(countKey, String.valueOf(latestCount));
        }
        // 2. 绝对写回 t_post.like_count，重复消费结果一致
        int updated = postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postId)
                .set(Post::getLikeCount, latestCount));
        if (updated == 0) {
            stringRedisTemplate.delete(markerKey);
            log.info("点赞计数回写跳过-帖子不存在：postId={}, likeCount={}", postId, latestCount);
            return;
        }
        // 3. 版本校验：一致则释放防抖标记；版本已变化则保留标记并重排延迟消息
        if (latestVersion == null) {
            // 版本键缺失（如缓存重建）：无法判断是否还有新变化，直接释放标记避免无限重排
            stringRedisTemplate.delete(markerKey);
        } else {
            Long released = stringRedisTemplate.execute(LIKE_FLUSH_RELEASE_SCRIPT,
                    List.of(versionKey, markerKey), latestVersion);
            if (released == null || released == 0L) {
                resendDelayMessage(postId, Long.parseLong(latestVersion));
            }
        }
        log.info("点赞计数回写成功：postId={}, likeCount={}, version={}", postId, latestCount, latestVersion);
    }

    /**
     * 重排延迟消息：回写期间计数版本发生变化时，确保最新计数最终被写回数据库。
     *
     * @param postId 帖子 ID
     * @param version 本次回写读取到的最新版本号
     */
    private void resendDelayMessage(Long postId, long version) {
        int delayLevel = Math.max(1, Math.min(feedProperties.getLikeFlushDelayLevel(), MAX_DELAY_LEVEL));
        try {
            Message<LikeCountFlushMessage> mqMessage = MessageBuilder
                    .withPayload(new LikeCountFlushMessage(postId, version))
                    .build();
            rocketMQTemplate.syncSend(FeedConstants.LIKE_COUNT_FLUSH_TOPIC, mqMessage, SEND_TIMEOUT_MS, delayLevel);
            log.info("点赞计数回写期间版本变化，已重排延迟消息：postId={}, version={}", postId, version);
        } catch (Exception e) {
            log.warn("点赞计数回写重排延迟消息失败：postId={}, version={}", postId, version, e);
        }
    }
}
