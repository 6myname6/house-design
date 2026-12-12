package com.housedesign.Service;

import com.housedesign.dto.request.EmailLoginRequest;
import com.housedesign.dto.request.LoginRequest;
import com.housedesign.dto.request.RegisterRequest;
import com.housedesign.dto.response.LoginInfoResponse;

/**
 * 注册、登录与会话令牌签发服务。
 *
 * <p>注册和邮箱登录依赖邮件验证码；密码登录支持账号及 IP 维度的失败限流。
 * 登录成功后签发 JWT，并将其写入活动令牌存储。</p>
 */
public interface LoginService {

    /**
     * 使用用户名、邮箱、邮件验证码和密码注册新用户。
     *
     * <p>验证码校验通过即被消费，随后检查用户名和邮箱唯一性，密码以 BCrypt 哈希保存；
     * 并发注册冲突由数据库唯一索引兜底并转换为业务提示。</p>
     *
     * @param registerRequest 注册请求参数
     * @return 新注册用户 ID
     */
    Long register(RegisterRequest registerRequest);

    /**
     * 使用用户名和密码登录。
     *
     * <p>登录前检查账号和 IP 锁定状态；用户不存在时执行一次虚拟密码校验以拉平响应耗时。
     * 失败会累计账号与 IP 失败次数，成功后清除账号计数并签发活动令牌。</p>
     *
     * @param loginRequest 用户名和密码登录参数
     * @param ip 客户端 IP，用于 IP 维度限流
     * @return 用户 ID 与新签发的 JWT
     */
    LoginInfoResponse loginByPassword(LoginRequest loginRequest, String ip);

    /**
     * 使用邮箱验证码登录，不负责自动注册。
     *
     * <p>验证码错误次数由验证码服务限制；验证通过后要求邮箱已经注册，再签发活动令牌。</p>
     *
     * @param emailLoginRequest 邮箱和邮件验证码登录参数
     * @return 用户 ID 与新签发的 JWT
     */
    LoginInfoResponse loginByEmail(EmailLoginRequest emailLoginRequest);
}
