package com.housedesign.controller;

import com.housedesign.Service.LoginService;
import com.housedesign.Utils.IpUtils;
import com.housedesign.Utils.JwtUtil;
import com.housedesign.Utils.Result;
import com.housedesign.annotation.NoRepeatSubmit;
import com.housedesign.common.ActiveTokenService;
import com.housedesign.common.EmailCodeService;
import com.housedesign.common.TokenBlackListService;
import com.housedesign.dto.request.EmailCodeRequest;
import com.housedesign.dto.request.EmailLoginRequest;
import com.housedesign.dto.request.LoginRequest;
import com.housedesign.dto.request.RegisterRequest;
import com.housedesign.dto.response.LoginInfoResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 认证接口：提供账号密码登录、注册、邮箱验证码登录、验证码发送及退出登录。
 */
@RequestMapping("/api/auth")
@RestController
@Slf4j
@RequiredArgsConstructor
public class LoginController {

    /** 已注销令牌黑名单服务。 */
    private final TokenBlackListService tokenBlackListService;

    /** 邮箱验证码发送与校验服务。 */
    private final EmailCodeService emailCodeService;

    /** 登录、注册及邮箱登录业务服务。 */
    private final LoginService userService;

    /** JWT 解析工具，退出时用于获取令牌所属用户。 */
    private final JwtUtil jwtUtil;

    /** 当前账号有效登录令牌服务，退出时用于清除在线令牌。 */
    private final ActiveTokenService activeTokenService;

    /**
     * 使用用户名和密码登录，并记录客户端 IP 用于登录风控。
     *
     * @param loginRequest 用户名、密码等登录参数
     * @param httpServletRequest 当前 HTTP 请求，用于提取客户端 IP
     * @return 登录成功后签发的 JWT
     */
    @PostMapping("/login")
    public Result<String> login(@RequestBody @Valid LoginRequest loginRequest,
            HttpServletRequest httpServletRequest) {
        // 1. 获取前端传入参数：用户名，密码
        log.info("用户：{}登录中...", loginRequest.getUsername());
        // 取Ip
        String ip = IpUtils.getClientIp(httpServletRequest);
        // 2.调用UserService.login方法登录用户
        LoginInfoResponse info = userService.loginByPassword(loginRequest, ip);
        // 3.根据登录结果返回响应
        return Result.success(info.getToken());
    }

    /**
     * 注册新用户，并通过防重注解避免短时间内重复提交。
     *
     * @param registerRequest 用户名、密码等注册参数
     * @return 新注册用户的 ID
     */
    @NoRepeatSubmit
    @PostMapping("/register")
    public Result<Long> register(@RequestBody @Valid RegisterRequest registerRequest) {
        // 1. 获取前端传入参数：用户名，密码
        log.info("注册：username={}", registerRequest.getUsername());
        // 2.调用UserService.register方法注册用户
        return Result.success(userService.register(registerRequest));
    }

    /**
     * 发送邮箱登录或注册验证码，并按客户端 IP 进行发送频率控制。
     *
     * @param emailCodeRequest 目标邮箱与验证码使用场景
     * @param httpServletRequest 当前 HTTP 请求，用于提取客户端 IP
     * @return 无业务数据的成功响应
     */
    @PostMapping("/email/code")
    public Result<String> postEmailCode(@RequestBody @Valid EmailCodeRequest emailCodeRequest,
            HttpServletRequest httpServletRequest) {
        String ip = IpUtils.getClientIp(httpServletRequest);
        emailCodeService.sendCode(emailCodeRequest.getEmail(), ip, emailCodeRequest.getScene());
        return Result.success();
    }

    /**
     * 使用邮箱验证码登录，邮箱必须已经注册。
     *
     * @param emailLoginRequest 邮箱及验证码等登录参数
     * @return 登录成功后签发的 JWT
     */
    @PostMapping("/email/login")
    public Result<String> emailCodeLogin(@RequestBody @Valid EmailLoginRequest emailLoginRequest) {
        LoginInfoResponse infoResponse = userService.loginByEmail(emailLoginRequest);
        return Result.success(infoResponse.getToken());
    }

    /**
     * 退出当前登录：将令牌加入黑名单，并清除该用户当前有效的登录令牌。
     *
     * @param authHeader 包含 Bearer 前缀的 Authorization 请求头
     * @return 退出成功的提示信息
     */
    @PostMapping("/logout")
    public Result<String> logout(@RequestHeader("Authorization") String authHeader) {
        String token = authHeader.substring(7);
        tokenBlackListService.blacklist(token);
        activeTokenService.delete(jwtUtil.getUserId(token));
        return Result.success("成功退出");
    }

}
