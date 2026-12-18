package com.housedesign.Service;

import com.housedesign.dto.response.FeedPageResult;
import com.housedesign.dto.response.PostResponse;

/**
 * 关注信息流服务（C-13）。
 *
 * <p>负责推/拉结合的关注流读取、游标分页与已读水位推进；Phase 3 先实现推模式收件箱读取，
 * Phase 4 扩展超大 V 读扩散合并。</p>
 */
public interface FeedService {

    /**
     * 查询当前用户关注信息流（游标分页）。
     *
     * <p>首次加载（cursor 为空）推进已读水位并清零红点；携带游标翻页不修改水位。
     * Redis 不可用时回退既有数据库查询，接口契约不变。</p>
     *
     * @param cursor 游标，格式 "&lt;score&gt;:&lt;postId&gt;"，为空表示首次加载
     * @param pageSize 每页条数（调用方已夹紧 1–50）
     * @return 关注信息流游标分页结果
     * @throws com.housedesign.common.BusinessException 游标格式非法时返回 400
     */
    FeedPageResult<PostResponse> followingFeed(String cursor, int pageSize);
}
