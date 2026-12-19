package com.housedesign.dto.response;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.housedesign.entity.KbDocumentStatus;
import com.housedesign.entity.KbSourceType;
import com.housedesign.entity.KbVisibility;

import lombok.Data;

/**
 * 知识库文档内容详情响应。
 *
 * <p>在文档元数据之外返回完整正文：TEXT 来源直接取原始录入文本，
 * FILE 等文件来源由当前版本的有效分块按顺序拼接；正文尚未解析完成时为 null。</p>
 */
@Data
public class KbDocumentContentResponse {

    /** 文档 ID */
    private Long id;

    /** 文档标题 */
    private String title;

    /** 来源类型：FILE / URL / TEXT */
    private KbSourceType sourceType;

    /** 原始文件名（TEXT 录入时为空） */
    private String fileName;

    /** 可见性：PUBLIC / PRIVATE */
    private KbVisibility visibility;

    /** 入库状态：PENDING=等待处理，PARSING=解析中，INDEXING=分块与索引中，READY=可检索，FAILED=入库失败 */
    private KbDocumentStatus status;

    /** 失败原因，仅 status = FAILED 时有值 */
    private String errorMessage;

    /** 当前文档版本 */
    private Integer version;

    /** 当前版本的分块数，READY 前为 0 */
    private Integer chunkCount;

    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime createdAt;

    /** 文档完整正文；TEXT 为原始录入文本，文件来源为当前版本有效分块按 chunk_no 拼接，尚未解析时为 null */
    private String content;
}
