package com.housedesign.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 对话引用：本次回答所依据的知识库分块，供前端定位原文。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ChatCitation {
    /** 引用来源的知识库文档 ID */
    private Long documentId;

    /** 引用来源的文档标题 */
    private String title;

    /** 引用来源的文档分块 ID */
    private Long chunkId;

    /** 引用分块所属章节标题；未识别到章节时为 null */
    private String heading;

    /** 引用的分块正文片段 */
    private String snippet;
}
