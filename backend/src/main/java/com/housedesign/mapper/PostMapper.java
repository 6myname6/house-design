package com.housedesign.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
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

    /**
     * 按主键游标分批查询帖子 ID（供布隆过滤器启动重建收集存量 ID）。
     *
     * <p>比 OFFSET 分页稳定：扫描期间有新帖插入也不会导致漏读或重复。</p>
     *
     * @param lastId 上一批最后一个帖子 ID（游标，首批传 0）
     * @param limit  单批最大条数
     * @return 大于游标的帖子 ID 列表，按主键升序
     */
    @Select("SELECT id FROM t_post WHERE id > #{lastId} ORDER BY id ASC LIMIT #{limit}")
    List<Long> selectIdsAfter(@Param("lastId") Long lastId, @Param("limit") int limit);
}
