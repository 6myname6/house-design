package com.housedesign.dto.response;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通用分页响应体。
 *
 * @param <T> 当前页记录的数据类型
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PageResult<T> {
    /** 符合查询条件的总记录数 */
    private long total;

    /** 当前页的数据记录 */
    private List<T> records;
}
