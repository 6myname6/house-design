package com.housedesign.dto.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * 帖子详情缓存值序列化单元测试（C-14）。
 *
 * <p>验证 {@link PostBaseCache} 经 Jackson 序列化/反序列化后字段无丢失，
 * 时间格式与接口响应一致（ISO 格式），供缓存命中与数据库回源返回逐字段对齐。</p>
 */
class PostBaseCacheSerializationTest {

    /** 与 Spring MVC 共用的序列化配置：注册 JavaTimeModule 并关闭时间戳格式 */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * 构造一份字段齐全的缓存值样例。
     *
     * @return 测试用 PostBaseCache
     */
    private PostBaseCache sample() {
        PostBaseCache base = new PostBaseCache();
        base.setId(42L);
        base.setUserId(52L);
        base.setAuthorName("张三");
        // 头像可为 null（用户未设置），序列化后须保留 null 而非丢字段
        base.setAuthorAvatar(null);
        base.setContent("北欧原木风客厅效果图，采光比想象中好很多。");
        base.setImages(List.of("https://example.com/a3f9.png"));
        base.setCreatedAt(LocalDateTime.of(2026, 10, 14, 11, 0, 0));
        base.setCommentCount(5);
        return base;
    }

    /**
     * 序列化再反序列化后所有字段无丢失。
     *
     * @throws Exception 序列化异常
     */
    @Test
    void roundTripKeepsAllFields() throws Exception {
        PostBaseCache origin = sample();
        String json = objectMapper.writeValueAsString(origin);
        PostBaseCache decoded = objectMapper.readValue(json, PostBaseCache.class);

        assertEquals(origin.getId(), decoded.getId());
        assertEquals(origin.getUserId(), decoded.getUserId());
        assertEquals(origin.getAuthorName(), decoded.getAuthorName());
        assertNull(decoded.getAuthorAvatar());
        assertEquals(origin.getContent(), decoded.getContent());
        assertEquals(origin.getImages(), decoded.getImages());
        assertEquals(origin.getCreatedAt(), decoded.getCreatedAt());
        assertEquals(origin.getCommentCount(), decoded.getCommentCount());
    }

    /**
     * 时间序列化为 ISO 格式字符串，与接口响应 createdAt 格式一致。
     *
     * @throws Exception 序列化异常
     */
    @Test
    void createdAtSerializesAsIsoString() throws Exception {
        String json = objectMapper.writeValueAsString(sample());
        assertTrue(json.contains("\"createdAt\":\"2026-10-14T11:00:00\""),
                "createdAt 应序列化为 ISO 格式，实际：" + json);
    }

    /**
     * 图片列表为空列表与 null 两种形态均能无损往返（纯文字帖子 images 可能为 null）。
     *
     * @throws Exception 序列化异常
     */
    @Test
    void emptyAndNullImagesRoundTrip() throws Exception {
        PostBaseCache emptyImages = sample();
        emptyImages.setImages(List.of());
        assertEquals(List.of(),
                objectMapper.readValue(objectMapper.writeValueAsString(emptyImages), PostBaseCache.class).getImages());

        PostBaseCache nullImages = sample();
        nullImages.setImages(null);
        assertNull(objectMapper.readValue(objectMapper.writeValueAsString(nullImages), PostBaseCache.class).getImages());
    }

    /**
     * commentCount 字段保留（写路径评论变化后失效缓存，读时以回源最新值为准）。
     *
     * @throws Exception 序列化异常
     */
    @Test
    void commentCountIsPreserved() throws Exception {
        PostBaseCache origin = sample();
        origin.setCommentCount(0);
        PostBaseCache decoded = objectMapper.readValue(objectMapper.writeValueAsString(origin), PostBaseCache.class);
        assertEquals(0, decoded.getCommentCount());
    }
}
