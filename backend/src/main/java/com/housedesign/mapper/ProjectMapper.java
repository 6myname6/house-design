package com.housedesign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.housedesign.entity.DesignProject;

/**
 * 设计项目数据访问 Mapper，负责 t_design_project 表的项目记录增删改查。
 *
 * <p>通用 CRUD 由 MyBatis-Plus 的 {@link BaseMapper} 提供。</p>
 */
public interface ProjectMapper extends BaseMapper<DesignProject> {

}
