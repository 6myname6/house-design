package com.housedesign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.User;

/**
 * 用户数据访问 Mapper，负责 t_user 表的用户记录增删改查。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface UserMapper extends BaseMapper<User> {
}
