package com.housedesign.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 安全基础组件配置：提供密码哈希编码器。
 */
@Configuration
public class SecurityConfig {

    /**
     * 创建 BCrypt 密码编码器，用于注册、改密时哈希密码及登录时校验密码。
     *
     * @return 使用 BCrypt 算法的密码编码器
     */
    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

}
