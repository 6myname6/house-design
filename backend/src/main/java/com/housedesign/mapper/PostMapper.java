package com.housedesign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.Post;

/**
 * 社区帖子数据访问 Mapper，负责 t_post 表的帖子内容、图片及互动计数增删改查。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface PostMapper extends BaseMapper<Post> {

}
