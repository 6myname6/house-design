package com.housedesign.entity;

/**
 * AI 生成任务状态机（对应 t_generated_model.status，VARCHAR 按枚举名存储）：
 * PENDING → PROCESSING → SUCCESS / FAILED
 */
public enum GenerationStatus {

    /** 任务已创建，等待处理 */
    PENDING,

    /** AI 正在生成模型或场景 */
    PROCESSING,

    /** 生成完成，结果 URL 或场景配置已就绪 */
    SUCCESS,

    /** 生成失败，失败原因记录在 errorMessage 中 */
    FAILED
}
