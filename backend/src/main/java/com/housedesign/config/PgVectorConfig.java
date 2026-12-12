package com.housedesign.config;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * RAG 向量库独立数据源：与 MySQL 主数据源隔离，
 * 不参与业务事务，只用于向量读写。
 */
@Configuration
@EnableConfigurationProperties(PgVectorProperties.class)
public class PgVectorConfig {

    /**
     * 创建独立的 pgvector Hikari 数据源，不参与 MySQL 业务事务。
     *
     * @param properties 向量库地址、账号及连接池参数
     * @return 应用关闭时自动调用 close 的向量库数据源
     */
    @Bean(name = "pgVectorDataSource", destroyMethod = "close")
    public HikariDataSource pgVectorDataSource(PgVectorProperties properties) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(properties.getUrl());
        config.setUsername(properties.getUsername());
        config.setPassword(properties.getPassword());
        config.setMaximumPoolSize(properties.getMaximumPoolSize());
        config.setConnectionTimeout(properties.getConnectionTimeoutMs());
        config.setPoolName("pg-vector-pool");
        return new HikariDataSource(config);
    }

    /**
     * 创建只访问向量库的 JdbcTemplate。
     *
     * @param dataSource 按名称限定的 pgvector 数据源，避免注入 MySQL 主数据源
     * @return 用于向量表 SQL 读写的 JdbcTemplate
     */
    @Bean(name = "pgVectorJdbcTemplate")
    public JdbcTemplate pgVectorJdbcTemplate(
            @Qualifier("pgVectorDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }
}
