package com.housedesign.mapper;

import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.Post;

/**
 * 社区帖子数据访问 Mapper，负责 t_post 表的帖子内容、图片及互动计数增删改查。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface PostMapper extends BaseMapper<Post> {

    /**
     * 查询当前库中最大的帖子 ID，用作关注流已读的帖子水位（同秒内新帖去重）。
     *
     * @return 最大帖子 ID；帖子表为空时返回 0
     */
    @Select("SELECT COALESCE(MAX(id), 0) FROM t_post")
    long selectMaxPostId();
}
