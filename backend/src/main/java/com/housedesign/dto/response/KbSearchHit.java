package com.housedesign.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识库检索命中的文档分块，包含来源信息、片段正文及相关度分数。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class KbSearchHit {
    /** 命中的文档分块 ID */
    private Long chunkId;

    /** 分块所属文档 ID */
    private Long documentId;

    /** 分块所属文档标题；文档不存在时为 null */
    private String documentTitle;

    /** 分块所属章节标题；未识别到章节时为 null */
    private String heading;

    /** 命中的分块正文片段，返回前可能已截断 */
    private String content;

    /** 原始召回相关度分数，通常为向量相似度或融合分数 */
    private double score;

    /** Rerank 重排相关度，0-1；未启用或降级时为 null */
    private Double rerankScore;

}
