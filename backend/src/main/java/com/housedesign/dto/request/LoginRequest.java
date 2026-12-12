package com.housedesign.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 账号密码登录请求体。
 */
@AllArgsConstructor
@NoArgsConstructor
@Data
public class LoginRequest {
    /** 用户名，必填且不能为空白 */
    @NotBlank(message = "用户名不能为空")
    private String username;

    /** 登录密码，必填且不能为空白 */
    @NotBlank(message = "密码不能为空")
    private String password;
}
