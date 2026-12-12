package com.housedesign.Service;

import com.housedesign.dto.request.KbSearchRequest;
import com.housedesign.dto.response.KbSearchResponse;

/**
 * 知识库检索服务。
 *
 * <p>在当前用户可见且已就绪的文档范围内执行向量与关键词混合召回，
 * 经融合、精排和阈值过滤后返回可展示、可引用的分块结果。</p>
 */
public interface KbSearchService {

    /**
     * 按查询文本和可选文档范围检索知识库。
     *
     * @param request 查询文本、topK、相似度下限及可选文档 ID 列表
     * @return 检索结果；无可见范围、无候选或未达到采纳阈值时 hit 为 false 且结果为空
     */
    KbSearchResponse search(KbSearchRequest request);

}
