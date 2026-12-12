package com.housedesign.Service;

import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.housedesign.dto.response.ProjectResponse;

/**
 * 设计项目管理服务。
 *
 * <p>项目归属于当前登录用户，创建时先将设计图上传到对象存储，再保存项目元数据；
 * 详情、删除和列表均按当前用户进行资源隔离。</p>
 */
public interface ProjectService {

    /**
     * 创建项目并上传设计图。
     *
     * <p>内部复用 FileStorageService.upload() 将设计图上传到 designs 目录，
     * 然后把 URL 存进 t_design_project.design_image_url。</p>
     *
     * @param name        项目名称
     * @param description 项目描述（可为空）
     * @param style       用户自定义风格要求（自由文本，如「原木色、温馨」），可为空
     * @param styleLabel  预设风格 code（如 "modern-minimalist"），可为空；
     *                    style 与 styleLabel 至少填一个，不可同时为空
     * @param designImage 设计图文件
     * @return 已创建项目的响应数据，预设风格会转换为中文标签
     */
    ProjectResponse createProject(String name, String description, String style, String styleLabel,
            MultipartFile designImage);

    /**
     * 查询当前用户的全部项目，按创建时间倒序排列。
     *
     * @return 当前用户名下的项目列表
     */
    List<ProjectResponse> listMyProjects();

    /**
     * 查询当前用户自己的项目详情。
     *
     * @param id 项目 ID
     * @return 项目详情及风格展示标签
     */
    ProjectResponse getProjectDetail(Long id);

    /**
     * 删除当前用户自己的项目。
     *
     * @param id 项目 ID；项目不存在或不属于当前用户时按 404 处理
     */
    void delProject(Long id);
}
