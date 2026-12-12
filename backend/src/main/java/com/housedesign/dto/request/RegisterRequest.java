package com.housedesign.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求体：用户名 + 邮箱 + 邮件验证码 + 密码。
 */
@Data
public class RegisterRequest {
    /** 邮箱格式校验正则：本地部分及域名允许指定字符，顶级域名至少 2 个英文字母 */
    private static final String EMAIL_REGEX = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";

    /** 用户名，必填，长度 3-32 字符 */
    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 32, message = "用户名长度3-32")
    private String username;

    /** 注册邮箱，必填且须符合 EMAIL_REGEX，最长 128 字符（A-11） */
    @NotBlank(message = "邮箱不能为空")
    @Size(max = 128, message = "邮箱长度不能超过128")
    @Pattern(regexp = EMAIL_REGEX, message = "邮箱格式错误")
    private String email;

    /** 邮箱收到的注册验证码，必填 */
    @NotBlank(message = "验证码不能为空")
    private String code;

    /** 登录密码，必填，长度 8-32 字符 */
    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 32, message = "密码长度8-32")
    private String password;
}
