package com.housedesign.Utils;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 客户端 IP 解析工具：优先读取 X-Forwarded-For 的首个地址，否则使用 Servlet 远端地址。
 */
public final class IpUtils {
    /** 工具类私有构造器，禁止实例化 */
    private IpUtils() {
    }

    /**
     * 获取客户端 IP。X-Forwarded-For 非空且不为 unknown 时，
     * 取多级代理链中第一个地址并去除首尾空白；不校验该头是否由可信代理写入。
     *
     * @param request 当前 HTTP 请求
     * @return 转发链中的首个客户端地址；没有有效转发头时返回 request.getRemoteAddr()
     */
    public static String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
            // 多级代理时取第一个
            return ip.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
