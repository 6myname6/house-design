package com.housedesign.common;

import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.housedesign.Service.EmailService;
import com.housedesign.Utils.RedisAtomicCounter;
import com.housedesign.Utils.UserContext;
import com.housedesign.entity.User;
import com.housedesign.mapper.UserMapper;

import cn.hutool.core.util.RandomUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 邮箱绑定/换绑（§10.8）：登录态下凭新邮箱验证码更新当前用户 email。
 * 安全要点：验证码 key 按 userId 归属（防越权替他人绑定）；新邮箱发码前与提交时两次占用校验，
 * 并发由 uk_email 唯一索引兜底；换绑只需新邮箱验证码（2026-10-17 决策，登录态即身份）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailBindService {
    /** 邮箱绑定验证码键前缀，后接当前用户 ID */
    private static final String CODE_KEY_PREFIX = "bind:email:code:";
    /** 邮箱绑定验证码重发间隔占位键前缀 */
    private static final String LIMIT_KEY_PREFIX = "bind:email:limit:";
    /** 每用户绑定邮箱发码日计数键前缀 */
    private static final String DAILY_KEY_PREFIX = "bind:email:daily:";
    /** 每用户绑定邮箱验证码错误次数键前缀 */
    private static final String FAIL_KEY_PREFIX = "bind:email:fail:";

    /** 绑定验证码有效期（秒），默认 300 */
    @Value("${app.email-bind.code-ttl-seconds:300}")
    private long codeTtlSeconds;

    /** 同一用户两次发码的最小间隔（秒），默认 60 */
    @Value("${app.email-bind.resend-interval-seconds:60}")
    private long resendIntervalSeconds;

    /** 每用户在统计窗口内允许的绑定发码总数，默认 10 */
    @Value("${app.email-bind.daily-limit:10}")
    private int dailyLimit;

    /** 绑定邮箱发码日计数窗口（秒），默认 86400 */
    @Value("${app.email-bind.daily-window-seconds:86400}")
    private long dailyWindowSeconds;

    /** 验证码、发送间隔和错误计数的 Redis 操作模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /** 提供带首次过期时间的原子发码计数 */
    private final RedisAtomicCounter redisAtomicCounter;
    /** 绑定验证码错误次数限制器 */
    private final LoginRateLimiter loginRateLimiter;
    /** 检查邮箱占用并更新当前用户资料 */
    private final UserMapper userMapper;
    /** 新邮箱验证码发送服务 */
    private final EmailService emailService;

    /**
     * 向待绑定的新邮箱发送验证码。
     * 发码前校验邮箱未被任何账号占用，并执行重发间隔和每日数量限制；
     * 发送异常时释放重发占位，日计数不回滚。
     *
     * @param email 待绑定的新邮箱地址
     * @throws BusinessException 邮箱已占用、发送过频或达到日限时抛出
     */
    public void sendBindCode(String email) {
        Long userId = UserContext.getUserId();

        // 占用预检：被任意账号（含自己当前邮箱——换绑发同邮箱无意义）绑定则拒绝，不发信不占位
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        if (count > 0) {
            log.warn("绑定发码被拒：邮箱{}已被占用，userId={}", email, userId);
            throw new BusinessException(400, "该邮箱已被其他账号绑定");
        }

        String limitKey = LIMIT_KEY_PREFIX + userId;
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(limitKey, "1", resendIntervalSeconds,
                TimeUnit.SECONDS);
        if (Boolean.FALSE.equals(acquired)) {
            Long remain = stringRedisTemplate.getExpire(limitKey);
            throw new BusinessException(429, "发送过于频繁，请" + remain + "秒后重试");
        }
        long dailyCount = redisAtomicCounter.incrWithTtl(DAILY_KEY_PREFIX + userId, dailyWindowSeconds);
        if (dailyCount > dailyLimit) {
            throw new BusinessException(429, "今日验证码发送次数已达上限，请明天再试");
        }

        String code = RandomUtil.randomNumbers(6);
        stringRedisTemplate.opsForValue().set(CODE_KEY_PREFIX + userId, code, codeTtlSeconds, TimeUnit.SECONDS);
        loginRateLimiter.clearCodeFailure(FAIL_KEY_PREFIX + userId);

        try {
            emailService.send(email, code);
            log.info("绑定邮箱验证码已发送：userId={}", userId);
        } catch (Exception e) {
            stringRedisTemplate.delete(limitKey);
            throw e;
        }
    }

    /**
     * 校验当前用户的新邮箱验证码并完成绑定或换绑。
     * 提交时再次检查邮箱占用，数据库唯一索引兜底并发冲突；
     * 成功后删除一次性验证码并清除错误计数。
     *
     * @param email 与发码阶段一致的待绑定邮箱
     * @param inputCode 用户提交的验证码
     * @return 原邮箱为空时返回“邮箱绑定成功”，否则返回“邮箱更换成功”
     * @throws BusinessException 已锁定、验证码错误、邮箱被占用、用户不存在或并发冲突时抛出
     */
    public String bindEmail(String email, String inputCode) {
        Long userId = UserContext.getUserId();
        String failKey = FAIL_KEY_PREFIX + userId;
        loginRateLimiter.checkCodeLocked(failKey);

        String codeKey = CODE_KEY_PREFIX + userId;
        String savedCode = stringRedisTemplate.opsForValue().get(codeKey);
        if (savedCode == null || !savedCode.equals(inputCode)) {
            loginRateLimiter.recordCodeFailure(failKey);
            throw new BusinessException(400, "验证码错误或已过期");
        }

        // 提交时二次占用校验（发码后可能已被并发绑定）
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        if (count > 0) {
            throw new BusinessException(400, "该邮箱已被其他账号绑定");
        }

        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(400, "用户不存在");
        }
        boolean wasBound = user.getEmail() != null && !user.getEmail().isBlank();
        user.setEmail(email);
        try {
            userMapper.updateById(user);
        } catch (DuplicateKeyException e) {
            // uk_email 并发兜底
            log.warn("邮箱绑定并发冲突：userId={}, email={}", userId, email);
            throw new BusinessException(400, "该邮箱已被其他账号绑定");
        }

        // 验证码一次性 + 清错误计数
        stringRedisTemplate.delete(codeKey);
        loginRateLimiter.clearCodeFailure(failKey);
        log.info("用户{}邮箱{}成功：{}", userId, wasBound ? "换绑" : "绑定", email);
        return wasBound ? "邮箱更换成功" : "邮箱绑定成功";
    }
}
