package com.housedesign.Service.impl;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.housedesign.Service.FeedFanoutService;
import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.dto.message.FeedFanoutMessage;
import com.housedesign.entity.FeedOutbox;
import com.housedesign.entity.Post;
import com.housedesign.mapper.FeedOutboxMapper;
import com.housedesign.mapper.FollowMapper;
import com.housedesign.mapper.PostMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 发帖扇出服务实现（C-13）。
 *
 * <p>中继：定时扫描 PENDING / SENT 超时任务发送 RocketMQ 普通消息；
 * 消费：校验帖子存在且为 PUSH 模式，按 (followee_id, follower_id) 索引分页拉取粉丝，
 * pipeline 批量 ZADD 收件箱并按容量裁剪，每批更新 cursor_follower_id 支持断点续跑。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeedFanoutServiceImpl implements FeedFanoutService {

    /** 发帖扇出任务 Mapper，用于扫描/更新任务状态与消费进度。 */
    private final FeedOutboxMapper outboxMapper;
    /** 帖子表 Mapper，用于校验帖子存在与读取权威发布时间。 */
    private final PostMapper postMapper;
    /** 关注关系 Mapper，用于分页拉取作者粉丝列表。 */
    private final FollowMapper followMapper;
    /** RocketMQ 模板，用于投递扇出消息。 */
    private final RocketMQTemplate rocketMQTemplate;
    /** Redis 模板，用于批量写入粉丝收件箱 ZSet。 */
    private final StringRedisTemplate stringRedisTemplate;
    /** Feed 配置：分页大小、收件箱容量、超时与重试上限。 */
    private final FeedProperties feedProperties;

    /** 应用时区：与 MySQL serverTimezone=Asia/Shanghai 对齐。 */
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");

    /** 中继单次扫描最大任务数。 */
    private static final int RELAY_BATCH_SIZE = 100;

    /**
     * {@inheritDoc}
     */
    @Override
    public void relayPendingOutbox() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        // 1. 待投递任务（PENDING 且到达重试时间）
        List<FeedOutbox> tasks = new ArrayList<>(outboxMapper.selectList(new LambdaQueryWrapper<FeedOutbox>()
                .eq(FeedOutbox::getStatus, FeedConstants.OUTBOX_STATUS_PENDING)
                .and(w -> w.isNull(FeedOutbox::getNextRetryAt).or().le(FeedOutbox::getNextRetryAt, now))
                .orderByAsc(FeedOutbox::getId)
                .last("LIMIT " + RELAY_BATCH_SIZE)));
        // 2. SENT 超时未完成视为可能丢消息，重发（消费端幂等）
        LocalDateTime sentDeadline = now.minusSeconds(Math.max(1, feedProperties.getOutboxSentTimeoutSeconds()));
        tasks.addAll(outboxMapper.selectList(new LambdaQueryWrapper<FeedOutbox>()
                .eq(FeedOutbox::getStatus, FeedConstants.OUTBOX_STATUS_SENT)
                .lt(FeedOutbox::getUpdatedAt, sentDeadline)
                .orderByAsc(FeedOutbox::getId)
                .last("LIMIT " + RELAY_BATCH_SIZE)));
        for (FeedOutbox task : tasks) {
            try {
                FeedFanoutMessage message = new FeedFanoutMessage(
                        task.getId(),
                        task.getPostId(),
                        task.getAuthorId(),
                        task.getCreatedAt() == null ? null : task.getCreatedAt().toString());
                rocketMQTemplate.syncSend(FeedConstants.FEED_FANOUT_TOPIC, message);
                outboxMapper.update(null, new LambdaUpdateWrapper<FeedOutbox>()
                        .eq(FeedOutbox::getId, task.getId())
                        .set(FeedOutbox::getStatus, FeedConstants.OUTBOX_STATUS_SENT)
                        .set(FeedOutbox::getNextRetryAt, null)
                        .set(FeedOutbox::getLastError, null)
                        .set(FeedOutbox::getUpdatedAt, LocalDateTime.now().withNano(0)));
                log.info("扇出任务投递成功：outboxId={}, postId={}", task.getId(), task.getPostId());
            } catch (Exception e) {
                handleRelayFailure(task, e);
            }
        }
    }

    /**
     * 处理中继投递失败：累加重试次数并按指数退避设置下次重试时间，超过上限置 FAILED。
     *
     * @param task 失败的任务快照
     * @param e 投递异常
     */
    private void handleRelayFailure(FeedOutbox task, Exception e) {
        int retry = (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1;
        int maxRetry = Math.max(1, feedProperties.getOutboxMaxRetry());
        boolean exhausted = retry > maxRetry;
        long backoffSeconds = Math.min(300L, 5L * (1L << Math.min(retry, 6)));
        LambdaUpdateWrapper<FeedOutbox> update = new LambdaUpdateWrapper<FeedOutbox>()
                .eq(FeedOutbox::getId, task.getId())
                .set(FeedOutbox::getRetryCount, retry)
                .set(FeedOutbox::getLastError, truncate(e.getMessage(), 500))
                .set(FeedOutbox::getUpdatedAt, LocalDateTime.now().withNano(0));
        if (exhausted) {
            update.set(FeedOutbox::getStatus, FeedConstants.OUTBOX_STATUS_FAILED)
                    .set(FeedOutbox::getNextRetryAt, null);
            log.error("扇出任务超过最大重试次数置 FAILED：outboxId={}, postId={}, retry={}",
                    task.getId(), task.getPostId(), retry);
        } else {
            update.set(FeedOutbox::getStatus, FeedConstants.OUTBOX_STATUS_PENDING)
                    .set(FeedOutbox::getNextRetryAt, LocalDateTime.now().withNano(0).plusSeconds(backoffSeconds));
            log.warn("扇出任务投递失败，稍后重试：outboxId={}, postId={}, retry={}, error={}",
                    task.getId(), task.getPostId(), retry, e.getMessage());
        }
        outboxMapper.update(null, update);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void handleFanoutMessage(FeedFanoutMessage message) {
        if (message == null || message.getOutboxId() == null) {
            log.warn("忽略非法扇出消息：{}", message);
            return;
        }
        FeedOutbox task = outboxMapper.selectById(message.getOutboxId());
        if (task == null) {
            log.warn("扇出任务不存在，忽略消息：outboxId={}", message.getOutboxId());
            return;
        }
        if (Integer.valueOf(FeedConstants.OUTBOX_STATUS_DONE).equals(task.getStatus())) {
            log.debug("扇出任务已完成，忽略重复消息：outboxId={}", task.getId());
            return;
        }
        Post post = postMapper.selectById(task.getPostId());
        if (post == null || !Integer.valueOf(FeedConstants.DELIVERY_MODE_PUSH).equals(post.getDeliveryMode())) {
            // 帖子已删除或非 PUSH 模式：无需扇出，直接收口
            markDone(task.getId());
            log.info("扇出任务跳过（帖子不存在或非 PUSH）：outboxId={}, postId={}", task.getId(), task.getPostId());
            return;
        }
        long score = toEpochMillis(post.getCreatedAt());
        long cursor = task.getCursorFollowerId() == null ? 0L : task.getCursorFollowerId();
        int pageSize = Math.max(1, feedProperties.getFanoutPageSize());
        int maxSize = Math.max(1, feedProperties.getInboxMaxSize());
        while (true) {
            List<Long> followerIds = followMapper.selectFollowerIdsPage(post.getUserId(), cursor, pageSize);
            if (followerIds == null || followerIds.isEmpty()) {
                break;
            }
            addToInboxes(followerIds, post.getId(), score, maxSize);
            cursor = followerIds.get(followerIds.size() - 1);
            outboxMapper.update(null, new LambdaUpdateWrapper<FeedOutbox>()
                    .eq(FeedOutbox::getId, task.getId())
                    .set(FeedOutbox::getCursorFollowerId, cursor)
                    .set(FeedOutbox::getUpdatedAt, LocalDateTime.now().withNano(0)));
            if (followerIds.size() < pageSize) {
                break;
            }
        }
        markDone(task.getId());
        log.info("扇出完成：outboxId={}, postId={}, lastFollowerId={}", task.getId(), post.getId(), cursor);
    }

    /**
     * 批量把帖子写入粉丝收件箱并按容量上限裁剪最旧条目（pipeline 减少网络往返）。
     *
     * @param followerIds 本批粉丝用户 ID
     * @param postId 帖子 ID
     * @param score 发布时间毫秒
     * @param maxSize 单用户收件箱容量上限
     */
    private void addToInboxes(List<Long> followerIds, Long postId, double score, int maxSize) {
        byte[] member = String.valueOf(postId).getBytes(StandardCharsets.UTF_8);
        stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (Long followerId : followerIds) {
                byte[] key = (FeedConstants.FEED_INBOX_PREFIX + followerId).getBytes(StandardCharsets.UTF_8);
                connection.zAdd(key, score, member);
                connection.zRemRange(key, 0, -(maxSize + 1L));
            }
            return null;
        });
    }

    /**
     * 将扇出任务标记为完成。
     *
     * @param outboxId 任务 ID
     */
    private void markDone(Long outboxId) {
        outboxMapper.update(null, new LambdaUpdateWrapper<FeedOutbox>()
                .eq(FeedOutbox::getId, outboxId)
                .set(FeedOutbox::getStatus, FeedConstants.OUTBOX_STATUS_DONE)
                .set(FeedOutbox::getLastError, null)
                .set(FeedOutbox::getUpdatedAt, LocalDateTime.now().withNano(0)));
    }

    /**
     * 将秒级 LocalDateTime 转为毫秒时间戳（与 ZSet score 对齐）。
     *
     * @param time 发布时间
     * @return 毫秒时间戳；time 为 null 时返回 0
     */
    private long toEpochMillis(LocalDateTime time) {
        return time == null ? 0L : time.atZone(APP_ZONE).toInstant().toEpochMilli();
    }

    /**
     * 截断错误信息，避免超过 last_error 列长度。
     *
     * @param text 原始信息
     * @param maxLen 最大长度
     * @return 截断后的信息
     */
    private String truncate(String text, int maxLen) {
        if (text == null) {
            return null;
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen);
    }
}
