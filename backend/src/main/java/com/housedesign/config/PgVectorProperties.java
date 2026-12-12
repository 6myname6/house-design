package com.housedesign.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * RAG 向量库连接配置（PostgreSQL + pgvector）。
 * 仅存向量，业务文本权威仍在 MySQL。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.rag.vector-store")
public class PgVectorProperties {

    /** PostgreSQL JDBC 连接地址，需指向启用 pgvector 扩展的向量库 */
    private String url;

    /** 向量库登录用户名 */
    private String username;

    /** 向量库登录密码，由配置环境变量注入，禁止在代码中硬编码 */
    private String password;

    /** Hikari 连接池最大连接数，默认 5 */
    private int maximumPoolSize = 5;

    /** 获取连接的超时时间（毫秒），默认 3000 */
    private long connectionTimeoutMs = 3000;
}
