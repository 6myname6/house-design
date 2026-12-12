package com.housedesign.common;

import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.housedesign.Service.EmailService;
import com.housedesign.Utils.RedisAtomicCounter;
import com.housedesign.entity.User;
import com.housedesign.mapper.UserMapper;

import cn.hutool.core.util.RandomUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 邮箱登录与注册验证码服务：按场景校验邮箱是否已注册，
 * 并实施重发间隔、邮箱与 IP 每日限额、验证码错误次数限制。
 */
@Slf4j
@RequiredArgsConstructor
@Component
public class EmailCodeService {
    /** 邮箱登录/注册验证码键前缀 */
    private static final String CODE_KEY_PREFIX = "email:code:login:";
    /** 同一邮箱重发间隔占位键前缀 */
    private static final String LIMIT_KEY_PREFIX = "email:limit:login:";
    /** 按邮箱统计每日发码量的键前缀 */
    private static final String DAILY_EMAIL_PREFIX = "email:daily:email:";
    /** 按来源 IP 统计每日发码量的键前缀 */
    private static final String DAILY_IP_PREFIX = "email:daily:ip:";
    /** 邮箱验证码错误次数键前缀 */
    private static final String FAIL_KEY_PREFIX = "email:fail:login:";

    /** 验证码有效期（秒），由 app.email.code-ttl-seconds 配置 */
    @Value("${app.email.code-ttl-seconds}")
    private long emailCodeTtlseconds;

    /** 单邮箱在每日窗口内允许的发码上限 */
    @Value("${app.email.daily-email-limit}")
    private int dailyEmailLimit;

    /** 单 IP 在每日窗口内允许的发码上限 */
    @Value("${app.email.daily-ip-limit}")
    private int emailIpLimit;

    /** 邮箱及 IP 发码日计数窗口（秒） */
    @Value("${app.email.daily-window-seconds}")
    private long emailWindowSeconds;

    /** 同一邮箱两次发码的最小间隔（秒） */
    @Value("${app.email.resend-interval-seconds}")
    private long emailResendIntervalSeconds;

    /** 验证码、重发占位及失败计数的 Redis 操作模板 */
    private final StringRedisTemplate stringRedisTemplate;
    /** 实际邮件发送服务 */
    private final EmailService emailService;
    /** 用于登录/注册场景的邮箱注册状态检查 */
    private final UserMapper userMapper;
    /** 验证码错误次数限制器 */
    private final LoginRateLimiter loginRateLimiter;
    /** 提供邮箱和 IP 日计数的原子自增 */
    private final RedisAtomicCounter redisAtomicCounter;

    /**
     * 校验场景与发码频率后生成并发送六位验证码。
     * register 要求邮箱未注册，login 要求邮箱已注册；
     * 发送失败会删除重发占位以允许立即重试，但已增加的日计数不回滚。
     *
     * @param email 收件邮箱，同时作为验证码和邮箱维度计数键的一部分
     * @param ip 客户端 IP，用于 IP 维度每日发码限制
     * @param scene 业务场景：register 或 login；其他值不做注册状态检查
     * @throws BusinessException 邮箱状态与场景不符、发送过频或超过邮箱/IP 日限时抛出
     */
    public void sendCode(String email, String ip, String scene) {
        // 拼key

        String limitLoginKey = LIMIT_KEY_PREFIX + email;// 验证码连续发送限制
        String dailyLimitKey = DAILY_EMAIL_PREFIX + email;// 邮箱日限
        String dailyIpLimitKey = DAILY_IP_PREFIX + ip;// IP日限
        String failCodeKey = FAIL_KEY_PREFIX + email;// 邮箱登录失败计数key

        Long userExists = userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        // scene:场景
        if ("register".equals(scene)) {
            // 注册场景
            if (userExists > 0) {
                log.warn("发码被拒：邮箱{}已注册，场景=register", email);
                throw new BusinessException(400, "该邮箱已注册，请直接登录");
            }
        }
        if ("login".equals(scene)) {
            // 登录场景
            if (userExists == 0) {
                log.warn("发码被拒：邮箱{}未注册，场景=login", email);
                throw new BusinessException(400, "该邮箱未注册，请先注册");
            }
        }
        Boolean isSended = stringRedisTemplate.opsForValue().setIfAbsent(limitLoginKey, "1", emailResendIntervalSeconds,
                TimeUnit.SECONDS);
        if (Boolean.FALSE.equals(isSended)) {
            log.warn("发送过于频繁");
            Long ttl = stringRedisTemplate.getExpire(limitLoginKey);
            throw new BusinessException(429, "发送过于频繁，请" + ttl + "秒后重试");
        }
        // 查邮箱发码日限：第二参数是计数 key 的 TTL（24h 窗口），不是阈值
        long emailSendTimes = redisAtomicCounter.incrWithTtl(dailyLimitKey, emailWindowSeconds);
        long ipSendTimes = redisAtomicCounter.incrWithTtl(dailyIpLimitKey, emailWindowSeconds);
        if (emailSendTimes > dailyEmailLimit) {
            log.warn("邮箱{}当日发码超限", email);
            throw new BusinessException(429, "今日验证码发送次数已达上限，请明天再试");
        }
        if (ipSendTimes > emailIpLimit) {
            log.warn("当前IP发码超限");
            throw new BusinessException(429, "当前网络今日请求次数过多，请明天再试");
        }
        // 生成邮箱验证码
        String code = RandomUtil.randomNumbers(6);
        String emailCodeKey = CODE_KEY_PREFIX + email;
        stringRedisTemplate.opsForValue().set(emailCodeKey, code, emailCodeTtlseconds, TimeUnit.SECONDS);
        // 清除失败次数
        loginRateLimiter.clearCodeFailure(failCodeKey);
        // 调emailService发送验证码
        try {
            emailService.send(email, code);
        } catch (Exception e) {
            stringRedisTemplate.delete(limitLoginKey);
            throw e;
        }
    }

    /**
     * 校验邮箱登录/注册验证码。
     * 错误时累计失败次数并返回 false，达到错误上限时限流器抛出 429；
     * 正确时删除验证码及错误计数，保证验证码只能成功使用一次。
     *
     * @param email 接收验证码的邮箱
     * @param inputCode 用户提交的验证码
     * @return 验证码存在且匹配返回 true；不存在、已过期或不匹配返回 false
     * @throws BusinessException 错误次数达到锁定上限时抛出 code=429 的异常
     */
    public boolean verify(String email, String inputCode) {
        String failCodeKey = FAIL_KEY_PREFIX + email;// 邮箱登录失败计数key
        String emailCodeKey = CODE_KEY_PREFIX + email;// 验证码key
        loginRateLimiter.checkCodeLocked(failCodeKey);
        String getCodeKey = stringRedisTemplate.opsForValue().get(emailCodeKey);
        if (getCodeKey == null || !inputCode.equals(getCodeKey)) {
            loginRateLimiter.recordCodeFailure(failCodeKey);
            return false;
        }
        stringRedisTemplate.delete(emailCodeKey);
        loginRateLimiter.clearCodeFailure(failCodeKey);
        return true;
    }
}
