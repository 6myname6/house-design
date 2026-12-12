package com.housedesign.Utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具类：负责令牌的生成、解析与校验。
 * 密钥与过期时间从 application.yml 的 app.jwt 下读取。
 */
@Slf4j
@Component
public class JwtUtil {

    /** HMAC-SHA 签名密钥（由 secret 字符串派生，secret 需 >= 32 字节以满足 HS256） */
    private final SecretKey key;

    /** 令牌有效期（毫秒），yml 中配置为 7 天 */
    private final long expirationMs;

    /**
     * 根据配置初始化 HMAC 签名密钥和令牌有效期。
     *
     * @param secret JWT 签名密钥原文，UTF-8 编码后至少需要 32 字节
     * @param expirationMs 签发令牌的有效期（毫秒）
     * @throws IllegalStateException 密钥不足 32 字节时阻止应用启动
     */
    public JwtUtil(@Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms}") long expirationMs) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT密钥长度不足，至少要求32字节");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
    }

    /**
     * 生成 JWT：subject 放 userId，自定义 claim 放 username，并写入签发时间和过期时间。
     * 注意：payload 只放非敏感信息，绝不放密码。
     *
     * @param userId 用户 ID，将转换为令牌 subject
     * @param username 用户名，写入 username claim
     * @return 使用 HMAC 密钥签名的紧凑 JWT 字符串
     */
    public String createToken(Long userId, String username) {
        Date now = new Date();
        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .claim("username", username)
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + expirationMs))
                .signWith(key)
                .compact();
    }

    /**
     * 解析并校验令牌（验签 + 验过期）。
     * 令牌非法/过期/被篡改时会抛 JwtException 系列异常，由调用方决定如何处理。
     *
     * @param token 不含 Bearer 前缀的原始 JWT
     * @return 验签通过的令牌声明集合
     * @throws io.jsonwebtoken.JwtException 令牌格式错误、签名不匹配或已过期时抛出
     * @throws IllegalArgumentException token 为 null 或空字符串时可能抛出
     */
    public Claims parseToken(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    /**
     * 解析令牌并从 subject 中取出用户 ID。
     *
     * @param token 原始 JWT
     * @return 令牌 subject 对应的用户 ID
     * @throws NumberFormatException subject 不是合法数字时抛出
     */
    public Long getUserId(String token) {
        return Long.valueOf(parseToken(token).getSubject());
    }

    /**
     * 解析令牌并取出 username 声明。
     *
     * @param token 原始 JWT
     * @return 令牌中的用户名；声明不存在时返回 null
     */
    public String getUsername(String token) {
        return parseToken(token).get("username", String.class);
    }

    /**
     * 校验令牌是否合法（供拦截器使用）。
     * 任何解析异常都视为非法，返回 false，不向上抛出。
     *
     * @param token 原始 JWT
     * @return 验签和有效期校验通过返回 true；任何解析异常返回 false
     */
    public boolean isValid(String token) {
        try {
            parseToken(token);
            return true;
        } catch (Exception e) {
            // 只记录异常类型，不打印 token 本身，避免令牌泄露进日志
            log.warn("JWT 校验失败：{}", e.getClass().getSimpleName());
            return false;
        }
    }
}
