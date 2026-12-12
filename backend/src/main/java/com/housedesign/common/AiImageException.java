package com.housedesign.common;

/**
 * AI 文生图调用异常：携带"是否可重试"语义。
 *
 * 429 限流 / 5xx 上游故障 / 超时 / 网络 IO → retryable=true（指数退避重试）；
 * 400 参数非法 / 401 Key 错误 / 403 欠费等 4xx → retryable=false（立即失败，重试只会放大限流）。
 */
public class AiImageException extends RuntimeException {

    /** 是否属于限流、上游故障、超时或网络错误等可重试场景 */
    private final boolean retryable;

    /** 上游 Retry-After 建议等待毫秒数（429 响应头携带），无则 null */
    private final Long retryAfterMillis;

    /**
     * 创建携带重试策略和上游等待建议的 AI 出图异常。
     *
     * @param message 异常原因，供业务日志和上层判断使用
     * @param retryable 是否允许按退避策略重试
     * @param retryAfterMillis 上游建议的等待毫秒数，可为 null
     * @param cause 原始异常，可为 null
     */
    public AiImageException(String message, boolean retryable, Long retryAfterMillis, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
        this.retryAfterMillis = retryAfterMillis;
    }

    /**
     * 判断该异常是否允许重试。
     *
     * @return true 表示可重试，false 表示参数、鉴权或欠费等不应重试的错误
     */
    public boolean isRetryable() {
        return retryable;
    }

    /**
     * 获取上游建议的重试等待时间。
     *
     * @return 建议等待毫秒数；上游未提供时返回 null
     */
    public Long getRetryAfterMillis() {
        return retryAfterMillis;
    }
}
