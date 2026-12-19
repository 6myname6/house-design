package com.housedesign.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.housedesign.dto.response.LikeResult;

/**
 * 帖子点赞计数服务（C-13）。
 *
 * <p>写路径：通过 Redis Lua 原子切换用户点赞集合与帖子实时计数，点赞关系经顺序消息异步落库，
 * 计数经延迟消息绝对回写数据库；读路径：批量读取实时计数与当前用户点赞状态，缓存缺失时回源数据库。</p>
 */
public interface LikeCounterService {

    /**
     * 切换当前用户对指定帖子的点赞状态，并返回实时点赞数与切换后的状态。
     *
     * <p>帖子不存在时返回 404；顺序消息重试与同步落库均失败时回滚缓存并返回 503。</p>
     *
     * @param postId 帖子 ID
     * @return 操作后的实时点赞总数与当前是否已赞
     */
    LikeResult toggleLike(Long postId);

    /**
     * 批量获取帖子实时点赞数（Redis 优先，缺失时回源 t_post.like_count 并回填缓存）。
     *
     * @param postIds 帖子 ID 列表
     * @return 帖子 ID 到实时点赞数的映射（不存在的帖子不包含在结果中）
     */
    Map<Long, Integer> getLikeCounts(List<Long> postIds);

    /**
     * 批量获取当前用户在给定帖子中的已点赞集合（Redis 优先，缓存缺失时按 t_post_like 回填）。
     *
     * @param userId 用户 ID
     * @param postIds 候选帖子 ID 列表
     * @return 该用户在候选帖子中已点赞的帖子 ID 集合
     */
    Set<Long> getLikedPostIds(Long userId, List<Long> postIds);
}
