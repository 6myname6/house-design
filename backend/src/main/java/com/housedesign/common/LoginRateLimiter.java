package com.housedesign.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.housedesign.Utils.RedisAtomicCounter;

import lombok.RequiredArgsConstructor;

import lombok.extern.slf4j.Slf4j;

/**
 * 登录与邮箱验证码失败限流器：分别按账号、来源 IP 和调用方指定的验证码业务键计数。
 * 计数达到阈值后在剩余锁定窗口内抛出 429 业务异常；非数字脏计数会被删除。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LoginRateLimiter {
    /** 读取失败计数、剩余过期时间及清理脏数据的 Redis 模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /** 账号密码登录失败计数 key 前缀 */
    private static final String LOGIN_KEY_PREFIX = "login:fail:";// 登录计数key前缀
    /** 同一 IP 登录失败计数 key 前缀 */
    private static final String IPKEY_PREFIX = "login:ip:fail:";

    /** 验证码允许的最大连续错误次数，默认 5 */
    @Value("${app.email.max-verify-fail-count:5}")
    private int maxVerifyFailCount;

    /** 单账号允许的最大登录失败次数，默认 5 */
    @Value("${app.login-limit.max-fail-count:5}")
    private int maxFailCount;

    /** 账号登录失败计数窗口及锁定时长（秒），默认 600 */
    @Value("${app.login-limit.lock-seconds:600}")
    private long lockSeconds;

    /** 单 IP 允许的最大登录失败次数，默认 20 */
    @Value("${app.login-limit.ip-max-fail-count:20}")
    private int ipMaxFailCount;

    /** IP 登录失败计数窗口及锁定时长（秒），默认 600 */
    @Value("${app.login-limit.ip-lock-seconds:600}")
    private long ipLockSeconds;

    /** 执行 Redis 脚本，完成 INCR 与首次 EXPIRE 的原子计数操作。 */
    private final RedisAtomicCounter redisAtomicCounter;

    /**
     * 根据计数键剩余 TTL 生成锁定提示，分钟数向上取整；
     * 键无有效过期时间时回退到账号锁定时长配置。
     *
     * @param key 登录失败计数 Redis 键
     * @return 包含预计等待分钟数的中文提示
     */
    private String buildLockMessage(String key) {
        Long ttl = stringRedisTemplate.getExpire(key);
        long remainSeconds = (ttl != null && ttl > 0 ? ttl : lockSeconds);
        long minutes = (remainSeconds + 59) / 60;

        return "登录失败次数达上限,请" + minutes + "分钟后重试";
    }

    /**
     * 登录前检查账号失败次数是否已达到锁定阈值。
     * 无计数时直接放行；计数无法解析时删除脏键并放行。
     *
     * @param username 登录账号，用于拼接账号维度计数键
     * @throws BusinessException 失败次数达到上限时抛出 code=429 的锁定异常
     */
    public void checkLocked(String username) {
        // 1.拼出完整key：前缀+username
        String key = LOGIN_KEY_PREFIX + username;
        // 2.查计数对应redis-cli 的GET
        String value = stringRedisTemplate.opsForValue().get(key);
        // 3.无记录则放行
        if (value == null) {
            return;
        }
        // 4.value强转
        try {
            int count = Integer.parseInt(value);
            // 5.判断是否超计数
            if (count >= maxFailCount) {
                log.warn("username:{}登录失败{}次,仍在锁定期", username, count);
                throw new BusinessException(429, buildLockMessage(key));
            }
        } catch (NumberFormatException e) {
            log.warn("发现脏记录");
            stringRedisTemplate.delete(key);
        }

    }

    /**
     * 原子增加一次账号登录失败计数，并在首次失败时设置计数窗口。
     * 增加后达到或超过阈值立即视为锁定并抛出 429。
     *
     * @param username 登录账号，用于拼接账号维度计数键
     * @throws BusinessException 本次计数达到失败上限时抛出 code=429 的锁定异常
     */
    public void recordFailure(String username) {
        // 1.拼出完整key：前缀+username
        String key = LOGIN_KEY_PREFIX + username;
        // 2.计数+1
        // 3.仅首次失败设置过期时间
        Long failCount = redisAtomicCounter.incrWithTtl(key, lockSeconds);

        // 4.输出日志
        log.info("username:{}登录失败{}次", username, failCount);
        if (failCount != null && failCount >= maxFailCount) {
            log.warn("username:{}登录失败{}次,已锁定", username, failCount);
            throw new BusinessException(429, buildLockMessage(key));
        }
    }

    /**
     * 登录成功后删除账号失败计数，解除此前累计的失败状态。
     *
     * @param username 登录成功的账号
     */
    public void clearOnSuccess(String username) {
        // 1.拼出完整key：前缀+username
        String key = LOGIN_KEY_PREFIX + username;
        // 2.清除记录
        stringRedisTemplate.delete(key);
    }

    /**
     * 登录前检查来源 IP 的失败次数是否已达到锁定阈值。
     * 无计数时放行；非数字脏计数会被删除。
     *
     * @param ip 客户端 IP，用于拼接 IP 维度计数键
     * @throws BusinessException IP 失败次数达到上限时抛出 code=429 的锁定异常
     */
    public void checkIpLocked(String ip) {
        // 1.拼出完整key：前缀+username
        String key = IPKEY_PREFIX + ip;
        // 2.查计数对应redis-cli 的GET
        String value = stringRedisTemplate.opsForValue().get(key);
        // 3.无记录则放行
        if (value == null) {
            return;
        }
        // 4.value强转
        try {
            int count = Integer.parseInt(value);
            // 5.判断是否超计数
            if (count >= ipMaxFailCount) {
                log.warn("同一IP登录失败{}次,仍在锁定期", count);
                throw new BusinessException(429, buildLockMessage(key));
            }
        } catch (NumberFormatException e) {
            log.warn("发现脏记录");
            stringRedisTemplate.delete(key);
        }
    }

    /**
     * 原子增加一次 IP 登录失败计数，并在首次失败时设置 IP 锁定窗口。
     *
     * @param ip 客户端 IP
     * @throws BusinessException 本次计数达到 IP 失败上限时抛出 code=429 的锁定异常
     */
    public void recordIpFailure(String ip) {
        // 1.拼出完整key：前缀+ip
        String key = IPKEY_PREFIX + ip;
        // 2.计数+1
        // 3.仅首次失败设置过期时间
        Long failCount = redisAtomicCounter.incrWithTtl(key, ipLockSeconds);
        // 4.输出日志
        log.info("当前IP登录失败{}次", failCount);
        if (failCount != null && failCount >= ipMaxFailCount) {
            log.warn("当前IP登录失败{}次,已锁定", failCount);
            throw new BusinessException(429, "当前IP登录失败" + failCount + "次,已锁定");
        }
    }

    /**
     * 检查指定验证码业务键的错误次数是否已达上限。
     * 不同场景由调用方提供完整 failKey，从而实现登录、改密和绑定邮箱的计数隔离。
     *
     * @param failKey 包含业务场景及用户或邮箱标识的完整失败计数键
     * @throws BusinessException 错误次数达到上限时抛出 code=429 的异常；脏计数会被清理并放行
     */
    public void checkCodeLocked(String failKey) {
        String value = stringRedisTemplate.opsForValue().get(failKey);
        if (value == null) {
            return;
        }
        try {
            int failCount = Integer.parseInt(value);
            if (failCount >= maxVerifyFailCount) {
                log.warn("验证码错误{}次,仍在锁定期", failCount);
                throw new BusinessException(429, "验证码错误次数过多，请重新获取验证码");
            }
        } catch (NumberFormatException e) {
            log.warn("发现脏记录");
            stringRedisTemplate.delete(failKey);
        }
    }

    /**
     * 记录一次验证码错误，计数窗口固定为 300 秒；达到上限时抛出 429。
     *
     * @param failKey 完整的验证码失败计数键
     * @throws BusinessException 本次错误使计数达到上限时抛出 code=429 的异常
     */
    public void recordCodeFailure(String failKey) {
        Long failCount = redisAtomicCounter.incrWithTtl(failKey, 300L);
        log.info("验证码错误{}次", failCount);
        if (failCount != null && failCount >= maxVerifyFailCount) {
            log.warn("验证码错误{}次,已锁定", failCount);
            throw new BusinessException(429, "验证码错误次数过多，请重新获取验证码");
        }
    }

    /**
     * 校验通过或重新发码时清除指定业务键的验证码错误计数。
     *
     * @param failKey 完整的验证码失败计数键
     */
    public void clearCodeFailure(String failKey) {
        stringRedisTemplate.delete(failKey);
    }
}
