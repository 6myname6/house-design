package com.housedesign.job;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.entity.Post;
import com.housedesign.mapper.PostLikeMapper;
import com.housedesign.mapper.PostMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 点赞计数定时对账任务（C-13）。
 *
 * <p>按配置周期扫描 {@code like:hot} 热帖集合，以最终事实表 {@code t_post_like} 的点赞关系数
 * 为准，修正 {@code t_post.like_count} 与 {@code like:count:{postId}} 的偏差；对账前后版本号
 * 不一致说明期间发生了新的点赞切换，本轮跳过该帖子，等待下一轮收敛。</p>
 *
 * <p>使用 {@code like:reconcile:lock} 分布式锁（SET NX PX）防止多实例重复执行；
 * 移除窗口外的过期热帖成员，控制扫描规模。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LikeReconcileJob {

    /** 帖子表 Mapper：读取旧计数并修正 t_post.like_count。 */
    private final PostMapper postMapper;
    /** 点赞关系 Mapper：以 t_post_like 的 COUNT(*) 作为对账最终事实。 */
    private final PostLikeMapper postLikeMapper;
    /** Redis 模板：分布式锁、like:hot 扫描、like:version 版本校验与 like:count 修正。 */
    private final StringRedisTemplate stringRedisTemplate;
    /** Feed 配置：对账周期与热帖扫描窗口。 */
    private final FeedProperties feedProperties;

    /** 单批扫描热帖数量。 */
    private static final int SCAN_BATCH_SIZE = 100;

    /**
     * 定时对账入口（默认 60s 一次，启动后 15s 首次执行）。
     *
     * <p>抢锁失败直接返回；执行期间异常只记录 warn 日志，不中断下一周期调度。</p>
     */
    @Scheduled(fixedDelayString = "${app.feed.like-reconcile-interval-ms:60000}",
            initialDelay = 15000)
    public void reconcile() {
        long intervalMs = Math.max(1000L, feedProperties.getLikeReconcileIntervalMs());
        Boolean locked;
        try {
            // 锁 TTL 取对账周期，覆盖本轮执行窗口，多实例下仅一个实例能进入对账
            locked = stringRedisTemplate.opsForValue().setIfAbsent(
                    FeedConstants.LIKE_RECONCILE_LOCK_KEY,
                    String.valueOf(System.currentTimeMillis()),
                    Duration.ofMillis(intervalMs));
        } catch (Exception e) {
            log.warn("点赞计数对账获取锁异常，跳过本轮：{}", e.getMessage());
            return;
        }
        if (!Boolean.TRUE.equals(locked)) {
            return;
        }
        try {
            doReconcile();
        } catch (Exception e) {
            log.warn("点赞计数对账执行异常：{}", e.getMessage());
        }
    }

    /**
     * 执行一轮对账：清理过期热帖成员，分页扫描窗口内热帖并逐帖修正计数偏差。
     */
    private void doReconcile() {
        long now = System.currentTimeMillis();
        long windowMillis = Math.max(1, feedProperties.getReconcileHotWindowHours()) * 3600_000L;
        long windowStart = now - windowMillis;
        // 清理窗口外的过期热帖成员，避免热帖集合无限增长
        stringRedisTemplate.opsForZSet().removeRangeByScore(FeedConstants.LIKE_HOT_KEY, 0, windowStart);
        int scanned = 0;
        int fixed = 0;
        for (long offset = 0; ; offset += SCAN_BATCH_SIZE) {
            Set<String> batch = stringRedisTemplate.opsForZSet().rangeByScore(
                    FeedConstants.LIKE_HOT_KEY, windowStart, Double.POSITIVE_INFINITY, offset, SCAN_BATCH_SIZE);
            if (batch == null || batch.isEmpty()) {
                break;
            }
            for (String member : batch) {
                scanned++;
                try {
                    Long postId = Long.valueOf(member);
                    if (reconcileOne(postId)) {
                        fixed++;
                    }
                } catch (Exception e) {
                    log.warn("点赞计数对账单帖异常：member={}, error={}", member, e.getMessage());
                }
            }
            if (batch.size() < SCAN_BATCH_SIZE) {
                break;
            }
        }
        if (fixed > 0) {
            log.info("点赞计数对账完成：scanned={}, fixed={}", scanned, fixed);
        }
    }

    /**
     * 对单个帖子执行版本校验与计数修正。
     *
     * <p>先读版本号，再以 t_post_like 统计最终事实，再次读版本号：两次版本不一致说明期间
     * 发生点赞切换，本轮跳过；版本稳定时按需修正数据库冗余计数与 Redis 实时计数。</p>
     *
     * @param postId 帖子 ID
     * @return 实际发生修正返回 true
     */
    private boolean reconcileOne(Long postId) {
        String versionKey = FeedConstants.LIKE_VERSION_PREFIX + postId;
        String versionBefore = stringRedisTemplate.opsForValue().get(versionKey);
        long actual = postLikeMapper.countByPostId(postId);
        String versionAfter = stringRedisTemplate.opsForValue().get(versionKey);
        if (!Objects.equals(versionBefore, versionAfter)) {
            log.info("点赞计数对账跳过-版本变化：postId={}, before={}, after={}",
                    postId, versionBefore, versionAfter);
            return false;
        }
        Post post = postMapper.selectById(postId);
        if (post == null) {
            // 帖子已删除：不做修正，热帖成员由窗口清理自然淘汰
            return false;
        }
        int actualCount = Math.toIntExact(actual);
        int dbCount = post.getLikeCount() == null ? 0 : post.getLikeCount();
        String countKey = FeedConstants.LIKE_COUNT_PREFIX + postId;
        String cachedRaw = stringRedisTemplate.opsForValue().get(countKey);
        int cacheCount = -1;
        if (cachedRaw != null) {
            try {
                cacheCount = Integer.parseInt(cachedRaw);
            } catch (NumberFormatException e) {
                // 脏缓存按缺失处理，下方直接以最终事实覆盖
                cacheCount = -1;
            }
        }
        boolean dbChanged = dbCount != actualCount;
        boolean cacheChanged = cacheCount != actualCount;
        if (!dbChanged && !cacheChanged) {
            return false;
        }
        if (dbChanged) {
            postMapper.update(null, new LambdaUpdateWrapper<Post>()
                    .eq(Post::getId, postId)
                    .set(Post::getLikeCount, actualCount));
        }
        if (cacheChanged) {
            stringRedisTemplate.opsForValue().set(countKey, String.valueOf(actualCount));
        }
        log.warn("点赞计数对账修复：postId={}, dbBefore={}, cacheBefore={}, actual={}",
                postId, dbCount, cachedRaw, actualCount);
        return true;
    }
}
