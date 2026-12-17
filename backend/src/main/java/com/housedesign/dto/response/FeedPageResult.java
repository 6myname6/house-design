package com.housedesign.dto.response;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 关注信息流游标分页响应体（C-13）。
 *
 * @param <T> 当前页记录的数据类型
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class FeedPageResult<T> {

    /** 当前页数据记录，按发布时间倒序、同时间按帖子 ID 倒序 */
    private List<T> records;

    /** 下一页游标，格式 "&lt;score&gt;:&lt;postId&gt;"；无更多数据时为 null */
    private String nextCursor;

    /** 是否还有更多数据 */
    private boolean hasMore;
}
