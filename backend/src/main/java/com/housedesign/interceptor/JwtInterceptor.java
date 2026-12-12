package com.housedesign.interceptor;

import com.housedesign.Utils.JwtUtil;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.ActiveTokenService;
import com.housedesign.common.TokenBlackListService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * JWT 认证拦截器：校验请求头中的 token，通过后把 userId 放入 UserContext。
 * 放行路径在 WebConfig 中配置（登录/注册不需要 token）。
 */
@RequiredArgsConstructor
@Component
public class JwtInterceptor implements HandlerInterceptor {

    /** JWT 解析与有效性校验工具。 */
    private final JwtUtil jwtUtil;

    /** 已注销或失效令牌的黑名单服务。 */
    private final TokenBlackListService tokenBlackListService;

    /** 当前账号有效登录令牌的校验服务，用于限制单点登录状态。 */
    private final ActiveTokenService activeTokenService;

    /**
     * 在控制器执行前校验 Bearer Token，并将通过校验的用户 ID 写入线程上下文。
     * OPTIONS 跨域预检请求直接放行；校验失败时写入 401 JSON 响应。
     *
     * @param request 当前 HTTP 请求，用于读取 Authorization 请求头和请求方法
     * @param response 当前 HTTP 响应，用于在拒绝时设置状态码和响应体
     * @param handler 即将执行的处理器
     * @return 校验通过或为预检请求时返回 true，否则返回 false
     * @throws Exception 写入 401 响应体时发生的 I/O 异常
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        // 跨域预检请求不携带自定义头，直接放行
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) {
            return reject(response, "未登录");
        }

        String token = auth.substring(7); // 去掉 "Bearer " 前缀
        if (!jwtUtil.isValid(token)) {
            return reject(response, "登录已过期，请重新登录");
        }

        // 写入身份前查黑名单
        if (tokenBlackListService.isBlacklisted(token)) {
            return reject(response, "token非法！");
        }
        Long userId = jwtUtil.getUserId(token);
        if (!activeTokenService.matchesActive(userId, token)) {
            return reject(response, "账号已在其他地方登录，请重新登录");
        }
        // 身份放入上下文，后续 Service 通过 UserContext.getUserId() 取用
        UserContext.setUserId(userId);
        return true;
    }

    /**
     * 请求处理完成后清理线程上下文，避免线程池复用导致用户身份串用。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param handler 已执行的处理器
     * @param ex 处理器执行过程中抛出的异常，无异常时为 null
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
            Exception ex) {
        // 线程池复用线程，必须清理，防止用户身份串到下一个请求
        UserContext.clear();
    }

    /**
     * 向客户端写入 HTTP 401 状态码和统一格式的 JSON 错误响应。
     *
     * @param response 当前 HTTP 响应
     * @param message 返回给客户端的未认证原因
     * @return 固定返回 false，用于中止后续处理器执行
     * @throws Exception 获取响应输出流或写入响应体时发生的 I/O 异常
     */
    private boolean reject(HttpServletResponse response, String message) throws Exception {
        response.setStatus(401);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"message\":\"" + message + "\",\"data\":null}");
        return false;
    }
}
