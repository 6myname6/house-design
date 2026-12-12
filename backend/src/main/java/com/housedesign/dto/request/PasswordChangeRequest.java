package com.housedesign.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通过邮箱验证码修改密码的请求参数。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PasswordChangeRequest {
    /** 验证通道，必填，须与发码时一致，固定为 email */
    @NotBlank(message = "通道不能为空")
    @Pattern(regexp = "^email$", message = "非法通道")
    private String channel;

    /** 邮箱收到的验证码，必填 */
    @NotBlank(message = "验证码不能为空")
    private String code;

    /** 新密码，必填，长度 8-32 字符 */
    @NotBlank(message = "新密码不能为空")
    @Size(min = 8, max = 32, message = "密码长度8-32")
    private String newPassword;
}
