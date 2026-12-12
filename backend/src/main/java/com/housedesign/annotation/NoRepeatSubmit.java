package com.housedesign.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 防重复提交注解：标记在 Controller 方法上，由切面按客户端 IP 与请求 URI
 * 在指定时间窗口内进行 Redis 占位校验，窗口内相同请求只放行一次。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface NoRepeatSubmit {

    /**
     * 防重时间窗口，窗口内相同请求只允许提交一次。
     *
     * @return 时间窗口长度，单位为秒，默认 5 秒
     */
    long interval() default 5;
}
