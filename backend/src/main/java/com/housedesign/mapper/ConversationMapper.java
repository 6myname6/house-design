package com.housedesign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.Conversation;

/**
 * 私信会话数据访问 Mapper，负责 t_conversation 表的会话与未读计数增删改查。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface ConversationMapper extends BaseMapper<Conversation> {
}
