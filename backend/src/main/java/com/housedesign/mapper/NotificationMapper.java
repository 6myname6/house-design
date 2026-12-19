package com.housedesign.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.Notification;

/**
 * 站内通知数据访问 Mapper，负责 t_notification 表的增删改查与分类已读标记。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface NotificationMapper extends BaseMapper<Notification> {

    /**
     * 将指定用户某一分类下的全部未读通知批量置为已读。
     *
     * @param userId 接收者用户 ID
     * @param category 通知分类：1=系统通知 / 2=互动消息
     * @return 实际更新行数
     */
    @Update("UPDATE t_notification SET is_read = 1 "
            + "WHERE user_id = #{userId} AND category = #{category} AND is_read = 0")
    int markCategoryRead(@Param("userId") Long userId, @Param("category") Integer category);
}
