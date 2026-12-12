package com.housedesign.Utils;

/**
 * 当前登录用户上下文。
 * 拦截器解析 JWT 后把 userId 存进来，业务代码随时取用，无需层层传参。
 *
 * 注意：必须在请求结束时调用 clear()（JwtInterceptor.afterCompletion 已做）。
 * Tomcat 线程池会复用线程，不清理会导致上一个用户的身份"串"到下一个请求。
 */
public class UserContext {

    /** 保存当前请求线程用户 ID 的 ThreadLocal，请求结束后必须移除以防线程复用串号 */
    private static final ThreadLocal<Long> CURRENT_USER_ID = new ThreadLocal<>();

    /**
     * 将当前登录用户 ID 绑定到当前线程，通常由 JWT 拦截器在鉴权通过后调用。
     *
     * @param userId 当前 JWT 对应的用户 ID
     */
    public static void setUserId(Long userId) {
        CURRENT_USER_ID.set(userId);
    }

    /**
     * 获取当前登录用户 ID；未经过拦截器的场景（如定时任务）返回 null。
     *
     * @return 当前线程绑定的用户 ID，未设置时返回 null
     */
    public static Long getUserId() {
        return CURRENT_USER_ID.get();
    }

    /**
     * 移除当前线程的用户 ID，应在请求完成后的拦截器回调中执行。
     */
    public static void clear() {
        CURRENT_USER_ID.remove();
    }
}
