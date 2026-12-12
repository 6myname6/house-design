package com.housedesign.common;

import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import com.housedesign.Service.EmailService;
import com.housedesign.Utils.RedisAtomicCounter;
import com.housedesign.Utils.UserContext;
import com.housedesign.entity.User;
import com.housedesign.mapper.UserMapper;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 修改密码验证码组件（A-5）：已登录用户凭本人绑定邮箱收到的验证码改密。
 * 安全要点：收件地址一律按 UserContext 中的 userId 查库得到，绝不使用请求体传入的邮箱；
 * Redis key 独立 pwd:* 前缀，与登录/注册验证码场景隔离，防越场重放。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordChangeService {
    /** 改密验证码键前缀，实际键还包含渠道和用户 ID */
    private static final String CODE_KEY_PREFIX = "pwd:code:";
    /** 改密验证码重发间隔占位键前缀 */
    private static final String LIMIT_KEY_PREFIX = "pwd:limit:";
    /** 每用户改密发码日计数键前缀 */
    private static final String DAILY_KEY_PREFIX = "pwd:daily:";
    /** 每用户改密验证码错误次数键前缀 */
    private static final String FAIL_KEY_PREFIX = "pwd:fail:";

    /** 改密验证码有效期（秒），默认 300 */
    @Value("${app.password-change.code-ttl-seconds:300}")
    private long codeTtlSeconds;

    /** 同一用户两次发码的最小间隔（秒），默认 60 */
    @Value("${app.password-change.resend-interval-seconds:60}")
    private long resendIntervalSeconds;

    /** 每用户在统计窗口内允许的改密发码总数，默认 10 */
    @Value("${app.password-change.daily-limit:10}")
    private int dailyLimit;

    /** 改密发码日计数窗口（秒），默认 86400 */
    @Value("${app.password-change.daily-window-seconds:86400}")
    private long dailyWindowSeconds;

    /** 验证码、发送间隔和计数的 Redis 操作模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /** 提供带首次过期时间的原子发码计数 */
    private final RedisAtomicCounter redisAtomicCounter;
    /** 改密验证码错误次数限制器 */
    private final LoginRateLimiter loginRateLimiter;
    /** 按当前用户 ID 查询并更新账号 */
    private final UserMapper userMapper;
    /** 新密码 BCrypt 哈希编码器 */
    private final BCryptPasswordEncoder passwordEncoder;
    /** 邮件验证码发送服务 */
    private final EmailService emailService;
    /** 改密成功后拉黑当前 JWT 的服务 */
    private final TokenBlackListService tokenBlackListService;

    /**
     * 向当前登录用户已绑定的邮箱发送改密验证码。
     * 依次校验用户与邮箱、60 秒重发间隔和每日数量；发送失败会释放重发占位但不回滚日计数。
     *
     * @param channel 验证码渠道，用于隔离 Redis 键；当前业务固定为 email
     * @throws BusinessException 用户不存在、未绑定邮箱、发送过频或达到日限时抛出
     */
    public void sendChangeCode(String channel) {
        Long userId = UserContext.getUserId();
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(400, "用户不存在");
        }
        // 取本人绑定邮箱：未绑定直接拒绝，不发信、不占位
        String target = user.getEmail();
        if (StrUtil.isBlank(target)) {
            throw new BusinessException(400, "当前账号未绑定邮箱，无法使用该方式验证");
        }

        String limitKey = LIMIT_KEY_PREFIX + userId;
        String dailyKey = DAILY_KEY_PREFIX + userId;
        // 60s 发送间隔
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(limitKey, "1", resendIntervalSeconds,
                TimeUnit.SECONDS);
        if (Boolean.FALSE.equals(acquired)) {
            Long remain = stringRedisTemplate.getExpire(limitKey);
            throw new BusinessException(429, "发送过于频繁，请" + remain + "秒后重试");
        }
        // 当日总量
        long dailyCount = redisAtomicCounter.incrWithTtl(dailyKey, dailyWindowSeconds);
        if (dailyCount > dailyLimit) {
            throw new BusinessException(429, "今日验证码发送次数已达上限，请明天再试");
        }

        String code = RandomUtil.randomNumbers(6);
        stringRedisTemplate.opsForValue().set(CODE_KEY_PREFIX + channel + ":" + userId, code, codeTtlSeconds,
                TimeUnit.SECONDS);
        // 重新发码 = 重新给 5 次错误机会
        loginRateLimiter.clearCodeFailure(FAIL_KEY_PREFIX + userId);

        try {
            emailService.send(target, code);
            log.info("改密验证码已发送：userId={}, channel={}", userId, channel);
        } catch (Exception e) {
            // 通道发送失败：删 60s 占位允许立即重试（日计数不回滚，防刷）
            stringRedisTemplate.delete(limitKey);
            throw e;
        }
    }

    /**
     * 校验验证码并修改密码；成功后删除验证码和错误计数，并把当前 token 拉黑。
     * 验证码错误会累计失败次数且保留原验证码，达到上限后由限流器拒绝继续尝试。
     *
     * @param channel 验证码渠道，必须与发码时一致
     * @param inputCode 用户提交的六位验证码
     * @param newPassword 新密码原文，经 BCrypt 哈希后写入数据库，本方法不记录其内容
     * @param rawToken 原始 JWT（不含 Bearer 前缀），由 Controller 从请求头截取传入
     * @throws BusinessException 已锁定、验证码错误或过期、用户不存在时抛出
     */
    public void changePassword(String channel, String inputCode, String newPassword, String rawToken) {
        Long userId = UserContext.getUserId();
        String failKey = FAIL_KEY_PREFIX + userId;
        // 锁定检查：错误已达 5 次直接 429
        loginRateLimiter.checkCodeLocked(failKey);

        String codeKey = CODE_KEY_PREFIX + channel + ":" + userId;
        String savedCode = stringRedisTemplate.opsForValue().get(codeKey);
        if (savedCode == null || !savedCode.equals(inputCode)) {
            // 错误计数 +1（内部达 5 次直接抛 429），保留验证码允许有效期内重试
            loginRateLimiter.recordCodeFailure(failKey);
            throw new BusinessException(400, "验证码错误或已过期");
        }

        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(400, "用户不存在");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);

        // 验证码一次性 + 清错误计数
        stringRedisTemplate.delete(codeKey);
        loginRateLimiter.clearCodeFailure(failKey);
        // 当前 token 立即失效（其余端旧 token 同样在过期前失效）
        tokenBlackListService.blacklist(rawToken);
        log.info("用户{}修改密码成功，旧 token 已拉黑", userId);
    }
}
