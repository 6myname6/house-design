package com.housedesign.Service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.housedesign.Service.FeedService;
import com.housedesign.Service.LikeCounterService;
import com.housedesign.Service.NotificationService;
import com.housedesign.Service.PostCacheService;
import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.mapper.CommentLikeMapper;
import com.housedesign.mapper.FeedOutboxMapper;
import com.housedesign.mapper.FollowMapper;
import com.housedesign.mapper.PostCommentMapper;
import com.housedesign.mapper.PostLikeMapper;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.UserMapper;

/**
 * 发帖分发模式判定单元测试（C-13）。
 *
 * <p>覆盖阈值边界：粉丝数等于阈值走 PUSH、超过阈值走 PULL；阈值调整只影响后续判定，
 * 已判定的帖子分发模式由 t_post.delivery_mode 固化，不随阈值变化回溯。</p>
 */
class FeedDeliveryModeTest {

    /** 关注关系 Mapper 模拟对象，提供作者粉丝数。 */
    private FollowMapper followMapper;
    /** Feed 配置，提供可动态调整的分发阈值。 */
    private FeedProperties feedProperties;
    /** 被测的帖子服务实现。 */
    private PostServiceImpl postService;

    /**
     * 构造仅依赖粉丝数与阈值的 PostServiceImpl 实例。
     */
    @BeforeEach
    void setUp() {
        followMapper = mock(FollowMapper.class);
        feedProperties = new FeedProperties();
        feedProperties.setFanoutThreshold(100);
        postService = new PostServiceImpl(
                mock(PostMapper.class),
                mock(UserMapper.class),
                mock(PostLikeMapper.class),
                mock(PostCommentMapper.class),
                mock(CommentLikeMapper.class),
                mock(FeedService.class),
                mock(FeedOutboxMapper.class),
                followMapper,
                feedProperties,
                mock(LikeCounterService.class),
                mock(NotificationService.class),
                mock(PostCacheService.class));
    }

    @Test
    void equalsThresholdUsesPushMode() {
        when(followMapper.selectCount(any())).thenReturn(100L);
        assertEquals(FeedConstants.DELIVERY_MODE_PUSH, postService.decideDeliveryMode(1L));
    }

    @Test
    void belowThresholdUsesPushMode() {
        when(followMapper.selectCount(any())).thenReturn(99L);
        assertEquals(FeedConstants.DELIVERY_MODE_PUSH, postService.decideDeliveryMode(1L));
    }

    @Test
    void aboveThresholdUsesPullMode() {
        when(followMapper.selectCount(any())).thenReturn(101L);
        assertEquals(FeedConstants.DELIVERY_MODE_PULL, postService.decideDeliveryMode(1L));
    }

    @Test
    void thresholdChangeOnlyAffectsLaterDecisions() {
        when(followMapper.selectCount(any())).thenReturn(11L);
        feedProperties.setFanoutThreshold(10);
        int decided = postService.decideDeliveryMode(1L);
        assertEquals(FeedConstants.DELIVERY_MODE_PULL, decided);
        // 已判定的分发模式固化在帖子上，阈值调整后旧判定结果不变
        feedProperties.setFanoutThreshold(1000);
        assertEquals(FeedConstants.DELIVERY_MODE_PULL, decided);
        // 新帖按调整后的新阈值重新判定
        assertEquals(FeedConstants.DELIVERY_MODE_PUSH, postService.decideDeliveryMode(2L));
    }
}
