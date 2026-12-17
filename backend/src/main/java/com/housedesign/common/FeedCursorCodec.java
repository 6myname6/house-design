package com.housedesign.common;

import com.housedesign.common.BusinessException;

/**
 * 关注流游标编解码工具（C-13）。
 *
 * <p>游标格式为 {@code "<score>:<postId>"}：score 为发布时间毫秒，postId 为同分时的次级排序键；
 * 解析失败或取值非法统一抛 400 业务异常。</p>
 */
public final class FeedCursorCodec {

    /** 工具类禁止实例化 */
    private FeedCursorCodec() {
    }

    /**
     * 游标解析结果。
     *
     * @param score 发布时间毫秒（ZSet score）
     * @param postId 帖子 ID（同分次级排序键）
     */
    public record Cursor(long score, long postId) {
    }

    /**
     * 编码游标。
     *
     * @param score 发布时间毫秒
     * @param postId 帖子 ID
     * @return 形如 {@code "1794882600000:102"} 的游标字符串
     */
    public static String encode(long score, long postId) {
        return score + ":" + postId;
    }

    /**
     * 解析并校验游标。
     *
     * @param cursor 游标字符串，不能为空
     * @return 游标解析结果
     * @throws BusinessException 游标为空、格式非法或取值非法时抛出 code=400「游标格式错误」
     */
    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            throw new BusinessException(400, "游标格式错误");
        }
        String[] parts = cursor.trim().split(":");
        if (parts.length != 2) {
            throw new BusinessException(400, "游标格式错误");
        }
        try {
            long score = Long.parseLong(parts[0]);
            long postId = Long.parseLong(parts[1]);
            if (score < 0 || postId <= 0) {
                throw new BusinessException(400, "游标格式错误");
            }
            return new Cursor(score, postId);
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "游标格式错误");
        }
    }
}
