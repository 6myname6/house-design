package com.housedesign.job;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.mapper.FollowMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 大 V 推/拉分层同步任务（C-13）。
 *
 * <p>粉丝数跨越阈值成为读扩散作者后，将其分页写入所有粉丝的 feed:pull_authors:{userId} 集合，
 * 保证已有关注者无需重新关注也能在关注流看到其后续读扩散帖子；已同步作者记录在
 * feed:tier:synced 中避免每轮重复全量同步。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FeedTierSyncJob {

    /** 关注关系 Mapper，用于扫描大 V 作者与分页拉取粉丝。 */
    private final FollowMapper followMapper;
    /** Redis 模板，用于批量写入粉丝拉取作者集合与已同步标记。 */
    private final StringRedisTemplate stringRedisTemplate;
    /** Feed 配置：分发阈值与分页大小。 */
    private final FeedProperties feedProperties;

    /**
     * 定时同步粉丝数超过阈值的大 V 作者到其粉丝的拉取作者集合（默认 60s 一次）。
     */
    @Scheduled(fixedDelayString = "${app.feed.tier-sync-interval-ms:60000}",
            initialDelayString = "${app.feed.tier-sync-initial-delay-ms:15000}")
    public void syncTier() {
        try {
            List<Long> bigVIds = followMapper.selectBigVAuthorIds(feedProperties.getFanoutThreshold());
            if (bigVIds == null || bigVIds.isEmpty()) {
                return;
            }
            Set<String> synced = stringRedisTemplate.opsForSet().members(FeedConstants.FEED_TIER_SYNCED_KEY);
            for (Long authorId : bigVIds) {
                String authorKey = String.valueOf(authorId);
                if (synced != null && synced.contains(authorKey)) {
                    continue;
                }
                syncAuthorToFollowers(authorId);
                stringRedisTemplate.opsForSet().add(FeedConstants.FEED_TIER_SYNCED_KEY, authorKey);
                log.info("大 V 拉取作者集合同步完成：authorId={}", authorId);
            }
        } catch (Exception e) {
            log.warn("大 V 拉取作者集合同步异常：{}", e.getMessage());
        }
    }

    /**
     * 分页拉取指定作者的粉丝，把该作者 ID 写入每个粉丝的 feed:pull_authors:{userId} 集合。
     *
     * @param authorId 大 V 作者用户 ID
     */
    private void syncAuthorToFollowers(Long authorId) {
        int pageSize = Math.max(1, feedProperties.getFanoutPageSize());
        long cursor = 0L;
        byte[] authorBytes = String.valueOf(authorId).getBytes(StandardCharsets.UTF_8);
        while (true) {
            List<Long> followerIds = followMapper.selectFollowerIdsPage(authorId, cursor, pageSize);
            if (followerIds == null || followerIds.isEmpty()) {
                break;
            }
            stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
                for (Long followerId : followerIds) {
                    byte[] key = (FeedConstants.FEED_PULL_AUTHORS_PREFIX + followerId).getBytes(StandardCharsets.UTF_8);
                    connection.sAdd(key, authorBytes);
                }
                return null;
            });
            cursor = followerIds.get(followerIds.size() - 1);
            if (followerIds.size() < pageSize) {
                break;
            }
        }
    }
}
