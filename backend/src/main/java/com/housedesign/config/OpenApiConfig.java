package com.housedesign.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI/Swagger 配置：文档元信息 + Bearer JWT 鉴权说明。
 * 访问：http://localhost:8080/swagger-ui.html
 * JSON：http://localhost:8080/v3/api-docs
 */
@Configuration
public class OpenApiConfig {

    /** OpenAPI 安全方案名称，用于关联全局安全要求与 Bearer JWT 定义 */
    private static final String SECURITY_SCHEME = "bearerAuth";

    /**
     * 构建接口文档元信息及全局 Bearer JWT 认证方案。
     *
     * @return 包含平台标题、版本和安全定义的 OpenAPI 对象
     */
    @Bean
    public OpenAPI houseDesignOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("筑梦家 HouseDesign API")
                        .description("房屋装修效果可视化平台后端接口文档")
                        .version("1.0.0"))
                // 全局声明需要 Bearer Token（登录/注册等免鉴权接口除外）
                .addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("登录接口返回的 token，格式：Bearer <token>")));
    }
}
