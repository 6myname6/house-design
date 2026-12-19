package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Data;

/**
 * 系统通知列表条目响应体：装修效果图生成成功/失败通知。
 */
@Data
public class SystemNotificationResponse {

    /** 通知 ID */
    private Long id;

    /** 通知类型：1=生成成功 / 2=生成失败 */
    private Integer type;

    /** 通知标题 */
    private String title;

    /** 通知正文快照（含项目名，失败时附原因） */
    private String content;

    /** 关联设计项目 ID，点击跳转 /projects/:projectId */
    private Long projectId;

    /** 关联生成任务 ID */
    private Long taskId;

    /** 通知创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime createdAt;
}
