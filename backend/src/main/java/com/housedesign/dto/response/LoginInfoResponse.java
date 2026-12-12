package com.housedesign.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 登录成功后返回给前端的信息：用户 ID + JWT 令牌。
 * 不含密码等敏感字段。
 */
@AllArgsConstructor
@NoArgsConstructor
@Data
public class LoginInfoResponse {
    /** 登录用户 ID */
    private Long id;

    /** JWT 访问令牌，后续请求用于身份鉴权 */
    private String token;
}
