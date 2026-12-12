package com.housedesign.dto.request;

import java.util.List;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识库搜索请求参数，封装检索问题、返回条数、文档范围和相似度下限。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class KbSearchRequest {
    /** 检索问题，必填且不能为空白，最长 500 字符 */
    @NotBlank(message = "问题不能为空")
    @Size(max = 500, message = "检索问题最长500字符")
    private String query;

    /** 返回条数，可空；默认 5，取值 1-20，越界按照边界收敛 */
    private Integer topK;

    /** 限定检索的文档 ID 列表，可空；不传则检索当前用户可见的全部文档 */
    private List<Long> documentIds;

    /** 相似度下限，可空；取值 0.0-1.0，不传取服务端默认配置 */
    @DecimalMax(value = "1.0", message = "minScore不合法")
    @DecimalMin(value = "0.0", message = "minScore不合法")
    private Double minScore;
}
