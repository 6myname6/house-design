package com.housedesign.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.Follow;

/**
 * 关注关系数据访问 Mapper，负责 t_follow 表的关注记录增删改查与关注动态未读统计。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface FollowMapper extends BaseMapper<Follow> {

    /**
     * 统计当前用户关注流中的未读新帖数。
     *
     * <p>口径：关注对象在当前用户关注之后发布、且晚于关注流已读时间的现存帖子数；
     * 无已读记录时视为从未读过；帖子删除后自然不计入。
     * 帖子时间与已读时间均为秒级 DATETIME，同一秒内发布的帖子用帖子 ID 与
     * last_read_post_id 比较去重，避免进入关注流后同秒新帖漏计红点。</p>
     *
     * @param userId 当前用户 ID（关注者）
     * @return 未读新帖数量
     */
    @Select("SELECT COUNT(*) FROM t_follow f "
            + "JOIN t_post p ON p.user_id = f.followee_id "
            + "LEFT JOIN t_follow_feed_read r ON r.user_id = f.follower_id "
            + "WHERE f.follower_id = #{userId} "
            + "AND p.created_at > f.created_at "
            + "AND (r.last_read_at IS NULL "
            + "     OR p.created_at > r.last_read_at "
            + "     OR (p.created_at = r.last_read_at AND p.id > COALESCE(r.last_read_post_id, 0)))")
    long countFeedUnread(@Param("userId") Long userId);

    /**
     * 按粉丝 ID 游标分页查询指定作者的粉丝列表（C-13 扇出消费端使用）。
     *
     * <p>走 idx_followee_follower (followee_id, follower_id) 索引，按 follower_id 升序返回，
     * 每批从上次最大 follower_id 之后继续，支持断点续跑。</p>
     *
     * @param followeeId 作者用户 ID
     * @param afterFollowerId 粉丝分页游标（返回 follower_id 大于该值的记录）
     * @param limit 单批最大条数
     * @return 粉丝用户 ID 列表（升序）
     */
    @Select("SELECT follower_id FROM t_follow WHERE followee_id = #{followeeId} "
            + "AND follower_id > #{afterFollowerId} ORDER BY follower_id LIMIT #{limit}")
    List<Long> selectFollowerIdsPage(@Param("followeeId") Long followeeId,
            @Param("afterFollowerId") long afterFollowerId,
            @Param("limit") int limit);
}
