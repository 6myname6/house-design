package com.housedesign.common;

import java.util.Date;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.housedesign.Utils.JwtUtil;

import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 单端登录活跃令牌服务：在 Redis 记录每个用户当前有效 JWT 的指纹，
 * 用于识别被后续登录挤下线的旧令牌；账本缺失或 Redis 故障时放行。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ActiveTokenService {
    /** 活跃令牌账本 Redis 操作模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /** JWT 解析器，用于计算活跃账本的剩余有效期 */
    private final JwtUtil jwtUtil;
    /** 活跃令牌键前缀，后接用户 ID */
    private static final String KEY_PREFIX = "login:active:";

    /**
     * 保存或覆盖用户当前活跃令牌指纹，TTL 与 JWT 剩余有效期一致；
     * 已过期令牌仍会写入至少 1 秒，避免产生非正数 TTL。
     *
     * @param userId 当前登录用户 ID
     * @param token  本次登录签发的原始 JWT
     */
    public void save(Long userId, String token) {
        String key = KEY_PREFIX + userId;
        String value = TokenBlackListService.sha256Hex(token);
        // 拿ttl
        // 1.取token
        Claims claims = jwtUtil.parseToken(token);
        Date expiration = claims.getExpiration();
        // 2.算ttl
        long ttlMs = expiration.getTime() - System.currentTimeMillis();
        if (ttlMs <= 0) {
            ttlMs = 1000L;
        }
        stringRedisTemplate.opsForValue().set(key, value, ttlMs, TimeUnit.MILLISECONDS);
    }

    /**
     * 判断令牌是否仍与用户当前活跃账本匹配。
     * 账本不存在、指纹一致或查询异常时返回 true；仅指纹不一致时返回 false。
     *
     * @param userId 用户 ID
     * @param token  待校验的原始 JWT
     * @return true 表示放行，false 表示该令牌已被其他登录取代
     */
    public boolean matchesActive(Long userId, String token) {
        try {
            String key = KEY_PREFIX + userId;
            String getSha256 = stringRedisTemplate.opsForValue().get(key);
            if (getSha256 == null) {
                return true;
            }
            String nowSha256 = TokenBlackListService.sha256Hex(token);
            if (nowSha256.equals(getSha256)) {
                return true;
            }
        } catch (Exception e) {
            log.error("查询互踢账本失效，执行fail-open放行", e);
            return true;
        }
        return false;
    }

    /**
     * 登出时删除用户的活跃令牌账本，使后续校验因账本缺失而按放行策略处理。
     *
     * @param userId 当前登出用户 ID
     */
    public void delete(Long userId) {
        stringRedisTemplate.delete(KEY_PREFIX + userId);
    }
}
