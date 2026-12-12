package com.housedesign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.CommentLike;

/**
 * 评论点赞数据访问 Mapper，负责 t_comment_like 表的点赞关系增删改查。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface CommentLikeMapper extends BaseMapper<CommentLike> {
}
