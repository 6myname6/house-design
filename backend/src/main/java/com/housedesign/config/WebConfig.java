package com.housedesign.config;

import com.housedesign.interceptor.JwtInterceptor;

import lombok.RequiredArgsConstructor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC Web 配置：注册 JWT 登录拦截器并维护免鉴权路径。
 */
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    /** 负责解析 JWT、校验登录状态并写入用户上下文的拦截器 */
    private final JwtInterceptor jwtInterceptor;

    /**
     * 将 JWT 拦截器应用于全部路径，仅放行登录注册、验证码发码、接口文档和健康检查端点。
     *
     * @param registry MVC 拦截器注册器
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/api/auth/login", "/api/auth/register",
                        "/api/auth/email/code", "/api/auth/email/login",
                        // Swagger/OpenAPI 文档不鉴权
                        "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
                        // Actuator 健康检查：仅容器网络内部（docker healthcheck）使用，无需 JWT
                        "/actuator/**");
    }
}
