package com.housedesign.config;

import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import com.zaxxer.hikari.HikariDataSource;

/**
 * MySQL 主数据源显式声明为 @Primary。
 * 原因：引入 PG 向量数据源后容器中存在两个 DataSource，
 * MyBatis-Plus 自动配置依赖 @ConditionalOnSingleCandidate，
 * 不标主数据源会导致 SqlSessionFactory 不装配。
 */
@Configuration
public class PrimaryDataSourceConfig {

    /**
     * 构建 MySQL 主数据源并绑定 Hikari 连接池配置。
     *
     * @param properties Spring Boot 已绑定的主数据源基础属性
     * @return 标记为首选的 Hikari 数据源，供 MyBatis-Plus 和业务事务使用
     */
    @Primary
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource dataSource(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }
}
