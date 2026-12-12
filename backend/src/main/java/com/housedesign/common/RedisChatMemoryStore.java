package com.housedesign.common;

import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 基于 Redis 的 LangChain4j 对话记忆存储：消息按会话 ID 序列化保存，
 * 每次更新都会重置整个会话的 TTL。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class RedisChatMemoryStore implements ChatMemoryStore {
    /** 对话记忆键前缀，后接 memoryId */
    private static final String KEY_PREFIX = "ai:memory:";
    /** 对话 JSON 的 Redis 读写模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /** 会话记忆过期时间（秒），由 app.ai.memory-ttl-seconds 配置 */
    @Value("${app.ai.memory-ttl-seconds}")
    private long ttlSeconds;

    /**
     * 删除指定会话的全部历史消息。
     *
     * @param memoryId 会话记忆标识，通常为会话 ID
     */
    @Override
    public void deleteMessages(Object memoryId) {
        String key = KEY_PREFIX + memoryId;
        stringRedisTemplate.delete(key);
    }

    /**
     * 读取并反序列化指定会话的历史消息。
     *
     * @param memoryId 会话记忆标识
     * @return 按原顺序保存的聊天消息列表；Redis 中无记录时返回空列表
     */
    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        // 从redis取对话消息
        String key = KEY_PREFIX + memoryId;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (json == null) {
            return List.of();
        }
        // josn字符串转化为List<ChatMessage>
        List<ChatMessage> list = ChatMessageDeserializer.messagesFromJson(json);
        return list;
    }

    /**
     * 用最新消息列表整体覆盖会话记忆，并重新设置 TTL。
     *
     * @param memoryId 会话记忆标识
     * @param list 最新的完整聊天消息列表，而非增量消息
     */
    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> list) {
        String key = KEY_PREFIX + memoryId;
        // 更新会话消息
        // 1 .先将会话消息序列化
        String json = ChatMessageSerializer.messagesToJson(list);
        // 2.将消息存入redis
        stringRedisTemplate.opsForValue().set(key, json, Duration.ofSeconds(ttlSeconds));
    }

}
