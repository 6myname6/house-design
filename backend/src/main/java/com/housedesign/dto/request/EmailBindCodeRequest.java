package com.housedesign.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 请求发送邮箱绑定验证码的参数。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EmailBindCodeRequest {
    /** 邮箱格式校验正则：本地部分及域名允许指定字符，顶级域名至少 2 个英文字母 */
    private static final String EMAIL_REGEX = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";

    /** 待绑定的邮箱，必填且须符合 EMAIL_REGEX，最长 128 字符 */
    @NotBlank(message = "邮箱不能为空")
    @Size(max = 128, message = "邮箱长度不能超过128")
    @Pattern(regexp = EMAIL_REGEX, message = "邮箱格式错误")
    private String email;
}
