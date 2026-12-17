package com.housedesign.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.PostLike;

/**
 * 帖子点赞数据访问 Mapper，负责 t_post_like 表的点赞关系增删改查（C-13 起为点赞最终事实表）。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供；幂等写入与统计方法供
 * 顺序消息消费端、缓存回填与定时对账使用。</p>
 */
public interface PostLikeMapper extends BaseMapper<PostLike> {

    /**
     * 幂等插入点赞关系（依赖 uk_post_user 唯一索引，重复投递不报错）。
     *
     * @param postId 帖子 ID
     * @param userId 点赞用户 ID
     * @return 实际插入行数（0 表示已存在）
     */
    @Insert("INSERT IGNORE INTO t_post_like(post_id, user_id, created_at) "
            + "VALUES(#{postId}, #{userId}, NOW())")
    int insertIgnore(@Param("postId") Long postId, @Param("userId") Long userId);

    /**
     * 按帖子与用户删除点赞关系（取消点赞幂等）。
     *
     * @param postId 帖子 ID
     * @param userId 点赞用户 ID
     * @return 实际删除行数
     */
    @Delete("DELETE FROM t_post_like WHERE post_id = #{postId} AND user_id = #{userId}")
    int deleteByPostAndUser(@Param("postId") Long postId, @Param("userId") Long userId);

    /**
     * 实时统计指定帖子的点赞关系数（对账最终事实口径）。
     *
     * @param postId 帖子 ID
     * @return 点赞关系总数
     */
    @Select("SELECT COUNT(*) FROM t_post_like WHERE post_id = #{postId}")
    long countByPostId(@Param("postId") Long postId);

    /**
     * 查询指定用户点赞过的全部帖子 ID（用于 like:user:{userId} 缓存缺失回填）。
     *
     * @param userId 用户 ID
     * @return 该用户点赞过的帖子 ID 列表
     */
    @Select("SELECT post_id FROM t_post_like WHERE user_id = #{userId}")
    List<Long> selectPostIdsByUserId(@Param("userId") Long userId);
}
