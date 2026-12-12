package com.housedesign.dto.response;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识库检索响应，包含回显问题、是否命中及命中分块列表。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class KbSearchResponse {
    /** 回显的检索问题 */
    private String query;

    /** 是否存在达到相似度阈值的命中；true=有命中，false=无命中 */
    private boolean hit;

    /** 命中的分块列表；无命中时为空列表 */
    private List<KbSearchHit> results;
}
