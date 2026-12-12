package com.housedesign.Service;

/**
 * 邮件发送通道，用于发送注册和登录验证码。
 */
public interface EmailService {
    /**
     * 向目标邮箱发送 HTML 格式的验证码邮件。
     *
     * @param target 收件人完整邮箱地址
     * @param code 待发送的验证码，日志中不得记录其明文
     */
    void send(String target, String code);
}
