package com.housedesign.controller;

import java.util.List;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.housedesign.common.BusinessException;
import com.housedesign.Service.ProjectService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.response.ProjectResponse;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 项目设计接口：创建带原始设计图的装修项目，并提供当前用户项目列表、详情与删除能力。
 */
@Slf4j
@RequestMapping("/api/projects")
@RequiredArgsConstructor
@RestController
@Validated
public class ProjectController {

    /** 项目业务服务，负责设计图存储、项目创建及归属校验。 */
    private final ProjectService projectService;

    /**
     * 创建项目并上传原始设计图；自定义风格要求与预设风格标签至少填写一项。
     *
     * @param name 项目名称，不能为空，最长 128 个字符
     * @param description 项目补充描述，最长 512 个字符，可为空
     * @param style 自定义风格或设计要求，最长 512 个字符，可与 styleLabel 二选一
     * @param styleLabel 预设风格标签编码，最长 32 个字符，可与 style 二选一
     * @param designImage 项目原始设计图，不能为空
     * @return 创建成功的项目详情
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<ProjectResponse> createProject(
            @RequestParam("name") @NotBlank(message = "项目名称不能为空") @Size(max = 128, message = "项目名称最长128个字符") String name,
            @RequestParam(value = "description", required = false) @Size(max = 512, message = "描述最多512个字符") String description,
            @RequestParam(value = "style", required = false) @Size(max = 512, message = "样式最多512个字符") String style,
            @RequestParam(value = "styleLabel", required = false) @Size(max = 32, message = "风格标签不合法") String styleLabel,
            @RequestParam("designImage") MultipartFile designImage) {

        // 校验：style（自定义要求）与 styleLabel（预设 code）至少填一个
        boolean hasStyle = style != null && !style.isBlank();
        boolean hasStyleLabel = styleLabel != null && !styleLabel.isBlank();
        if (!hasStyle && !hasStyleLabel) {
            throw new BusinessException(400, "请至少填写风格要求或选择风格标签");
        }
        if (designImage == null || designImage.isEmpty()) {
            throw new BusinessException(400, "上传图片不能为空，请上传图片");
        }
        ProjectResponse projectResponse = projectService.createProject(name, description, style, styleLabel,
                designImage);
        return Result.success(projectResponse);
    }

    /**
     * 查询当前登录用户创建的全部项目。
     *
     * @return 当前用户的项目列表
     */
    @GetMapping()
    public Result<List<ProjectResponse>> list() {
        return Result.success(projectService.listMyProjects());
    }

    /**
     * 查询指定项目的详细信息，包括项目资料与设计图访问地址。
     *
     * @param id 项目 ID
     * @return 项目详情
     */
    @GetMapping("/{id}")
    public Result<ProjectResponse> getProjectDetail(@PathVariable(value = "id") Long id) {

        return Result.success(projectService.getProjectDetail(id));
    }

    /**
     * 删除指定项目记录，业务层校验项目是否存在及其归属。
     *
     * @param id 待删除项目 ID
     * @return 删除成功的提示信息
     */
    @DeleteMapping("/{id}")
    public Result<String> delProject(@PathVariable(value = "id") Long id) {
        projectService.delProject(id);
        return Result.success("删除成功");
    }

}
