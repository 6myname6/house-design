package com.housedesign.aspect;

import java.lang.reflect.Method;
import java.time.Duration;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.housedesign.Utils.IpUtils;
import com.housedesign.annotation.NoRepeatSubmit;
import com.housedesign.common.BusinessException;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 防重复提交切面：拦截标注 {@link NoRepeatSubmit} 的方法，使用 Redis
 * 对客户端 IP 与请求 URI 的组合进行短期占位，并在业务异常时释放占位。
 */
@Slf4j
@Component
@Aspect
@RequiredArgsConstructor
public class NoRepeatSubmitAspect {

    /** Redis 防重键的统一前缀。 */
    private static final String KEY_PREFIX = "repeat:";

    /** 用于执行 SETNX 占位、设置过期时间及删除占位的 Redis 客户端。 */
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 定义所有标注 {@link NoRepeatSubmit} 注解的方法为切点。
     */
    @Pointcut("@annotation(com.housedesign.annotation.NoRepeatSubmit)")

    public void repeatSubmitPointcut() {
    }

    /**
     * 环绕执行防重校验与目标方法；未取得占位时拒绝请求，目标方法异常时删除本次占位。
     *
     * @param pjp 当前被拦截方法的连接点，用于获取方法签名并继续执行目标方法
     * @return 目标方法的原始返回值
     * @throws Throwable 目标方法抛出的异常，或获取请求、写入 Redis 时发生的异常
     */
    @Around("repeatSubmitPointcut()")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        org.aspectj.lang.reflect.MethodSignature signature = (org.aspectj.lang.reflect.MethodSignature) pjp
                .getSignature();
        // 拿method/interval
        Method method = signature.getMethod();
        NoRepeatSubmit annotation = method.getAnnotation(NoRepeatSubmit.class);
        long interval = annotation.interval();
        log.info("防重切面命中，interval={}秒", interval);
        // 取request
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attrs.getRequest();
        String clientIp = IpUtils.getClientIp(request);
        // 拼key
        String key = KEY_PREFIX + request.getRequestURI() + ":" + clientIp;
        // SETNX占位
        Boolean acquired = stringRedisTemplate.opsForValue()
                .setIfAbsent(key, "1", Duration.ofSeconds(interval));
        if (Boolean.FALSE.equals(acquired)) {
            log.warn("重复提交被拦截：{}", key);
            throw new BusinessException(409, "操作太频繁，请稍后再试");
        }
        // 执行业务
        try {
            return pjp.proceed();
        } catch (Throwable e) {
            stringRedisTemplate.delete(key);
            throw e;
        }
    }

}
