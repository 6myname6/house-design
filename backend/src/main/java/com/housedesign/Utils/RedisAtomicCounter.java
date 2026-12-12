package com.housedesign.Utils;

import java.util.Collections;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * 基于Redis的原子计数器
 * RedisAtomicCounter
 */
@Component
@RequiredArgsConstructor
public class RedisAtomicCounter {
    /** 执行 Lua 计数脚本的 Redis 模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /**
     * “自增并仅在第一次计数时设置过期时间”的 Lua 脚本。
     * KEYS[1] 为计数键，ARGV[1] 为 TTL 秒数，返回自增后的计数值。
     */
    private static final DefaultRedisScript<Long> script = new DefaultRedisScript<>(
            "local count = redis.call('INCR', KEYS[1])\n" + //
                    "if count == 1 then\n" + //
                    "    redis.call('EXPIRE', KEYS[1], ARGV[1])\n" + //
                    "end\n" + //
                    "return count",
            Long.class);

    /**
     * 原子自增计数；仅当自增结果为 1（即首次创建计数）时设置过期时间，
     * 后续自增不重置 TTL，从而保持固定的统计窗口。
     *
     * @param key 计数 Redis 键
     * @param ttlSeconds 首次计数时设置的过期时间（秒）
     * @return 自增后的计数值；Redis 脚本正常执行时非 null
     */
    public long incrWithTtl(String key, long ttlSeconds) {
        return stringRedisTemplate.execute(script, Collections.singletonList(key), String.valueOf(ttlSeconds));
    }
}
