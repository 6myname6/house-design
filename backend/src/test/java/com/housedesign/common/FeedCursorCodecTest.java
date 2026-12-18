package com.housedesign.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * 关注流游标编解码单元测试（C-13）。
 */
class FeedCursorCodecTest {

    @Test
    void encodeAndDecodeRoundTrip() {
        String cursor = FeedCursorCodec.encode(1794882600000L, 102L);
        assertEquals("1794882600000:102", cursor);
        FeedCursorCodec.Cursor decoded = FeedCursorCodec.decode(cursor);
        assertEquals(1794882600000L, decoded.score());
        assertEquals(102L, decoded.postId());
    }

    @Test
    void decodeTrimsWhitespace() {
        FeedCursorCodec.Cursor decoded = FeedCursorCodec.decode(" 100:20 ");
        assertEquals(100L, decoded.score());
        assertEquals(20L, decoded.postId());
    }

    @Test
    void decodeRejectsNullAndBlank() {
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode(null)).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("   ")).getCode());
    }

    @Test
    void decodeRejectsMalformedFormat() {
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("abc")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("1:2:3")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("x:2")).getCode());
    }

    @Test
    void decodeRejectsOutOfRangeValues() {
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("-1:10")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("100:0")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> FeedCursorCodec.decode("100:-5")).getCode());
    }
}
