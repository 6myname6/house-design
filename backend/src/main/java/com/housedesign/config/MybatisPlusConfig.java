package com.housedesign.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置：注册 MySQL 分页内部拦截器并限制单页最大条数。
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * 创建 MyBatis-Plus 拦截器链，启用 MySQL 方言分页且单页最多返回 50 条。
     *
     * @return 已加入分页拦截器的 MyBatis-Plus 拦截器
     */
    @Bean

    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        // 配置MybatisPlus分页插件
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 开启分页优化
        PaginationInnerInterceptor paginationInnerInterceptor = new PaginationInnerInterceptor(DbType.MYSQL);
        paginationInnerInterceptor.setMaxLimit(50L);
        interceptor.addInnerInterceptor(paginationInnerInterceptor);
        return interceptor;
    }
}
