package com.housedesign.Service;

import com.housedesign.dto.cache.PostBaseCache;

/**
 * 热点帖子缓存服务接口（C-14）。
 *
 * <p>提供帖子详情基础数据的多级缓存读取（本地热点缓存 → Redis → 数据库）与写后失效能力，
 * 并在读取/互动时记录帖子热度供热点识别与定时预热使用。缓存三防细节（穿透/击穿/雪崩）
 * 由实现类封装，调用方只关心基础数据与失效语义。</p>
 */
public interface PostCacheService {

    /**
     * 获取帖子基础展示数据（作者昵称/头像、正文、图片、发布时间、评论数）。
     *
     * <p>读取顺序：本地热点缓存（逻辑过期则返回旧值并异步刷新）→ 布隆过滤器 → Redis 详情缓存 →
     * 空值缓存 → 互斥重建回源数据库并回填；ID 非法、不存在或已删除时返回 null，由调用方统一抛 404。
     * Redis 不可用时按熔断状态降级为本地缓存或受控回源数据库。</p>
     *
     * @param postId 帖子 ID（必须为正数）
     * @return 帖子基础数据；帖子不存在时返回 null
     */
    PostBaseCache getBasePost(Long postId);

    /**
     * 在数据库事务提交后失效指定帖子的详情缓存。
     *
     * <p>动作：删除 Redis 详情缓存键与空值缓存键、移除本机本地热点条目、发送 RocketMQ 广播消息通知
     * 全部实例移除本地热点条目。无事务时立即执行；广播与缓存删除失败仅告警，不影响主写流程。</p>
     *
     * @param postId 帖子 ID
     * @param reason 失效原因（DELETE_POST / COMMENT_ADDED / COMMENT_REPLIED / COMMENT_DELETED）
     */
    void evictAfterCommit(Long postId, String reason);

    /**
     * 将新发布的帖子 ID 写入防穿透布隆过滤器。
     *
     * <p>写入失败仅告警，不影响发帖主流程（fail-open）。</p>
     *
     * @param postId 新帖子 ID
     */
    void addToBloom(Long postId);

    /**
     * 记录一次帖子详情读取热度（本机聚合，由定时任务批量上报热点排行榜）。
     *
     * @param postId 帖子 ID
     */
    void recordHotRead(Long postId);

    /**
     * 记录一次帖子互动热度（点赞、评论、回复等，本机聚合后批量上报）。
     *
     * @param postId 帖子 ID
     * @param weight 热度权重（点赞 5、评论/回复 3）
     */
    void recordHotInteraction(Long postId, int weight);

    /**
     * 移除本机本地热点缓存中的指定帖子条目（供失效广播消费端与热点预热任务调用）。
     *
     * @param postId 帖子 ID
     */
    void removeLocalHot(Long postId);
}
