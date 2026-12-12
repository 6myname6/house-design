package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.housedesign.entity.GenerationStatus;

import lombok.Data;

/**
 * AI 生成任务详情响应，包含任务状态、模型产物地址、场景配置及失败原因。
 */
@Data
public class GenerationResponse {

    /** 生成任务 ID */
    private Long id;

    /** 所属项目 ID */
    private Long projectId;

    /** 任务状态：PENDING/PROCESSING/SUCCESS/FAILED（枚举序列化为枚举名） */
    private GenerationStatus status;

    /** 实际使用的 AI 提供方标识（如 mock / bailian） */
    private String provider;

    /** 3D 模型（glb/gltf）URL；未生成 3D 模型时为空 */
    private String modelUrl;

    /** 预览缩略图 URL；未生成时为空 */
    private String previewImageUrl;

    /** 首屏房间的全景/效果图 URL；未生成时为空 */
    private String panoramaUrl;

    /** 场景配置 JSON 字符串（如 photo-tour v2，前端按 type 渲染）；未生成时为空 */
    private String sceneConfig;

    /** 任务失败原因（如限流、额度或 Key 错误）；仅失败时有值 */
    private String errorMessage;

    /** 创建时间 */
    @JsonFormat
    private LocalDateTime createdAt;

    /** 更新时间 */
    @JsonFormat
    private LocalDateTime updatedAt;
}