package com.housedesign.dto.response;

import lombok.Data;

/**
 * 当前用户的个人资料响应，邮箱仅返回掩码形式。
 */
@Data
public class PersonalDataResponse {
    /** 用户 ID */
    private Long id;

    /** 登录用户名 */
    private String username;

    /** 展示昵称 */
    private String nickname;

    /** 头像可访问 URL */
    private String avatar;

    /** 掩码邮箱（如 3***@qq.com），未绑定为 null */
    private String maskedEmail;
}
