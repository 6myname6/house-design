package com.housedesign.common;

import lombok.Getter;

/**
 * 业务异常：携带业务错误码，由全局异常处理器转换为统一 Result。
 * 对应接口文档 §1.3 错误码约定，如 404 = 资源不存在。
 */
@Getter
public class BusinessException extends RuntimeException {

    /** 业务错误码（如 400/404） */
    private final int code;

    /**
     * 创建带指定业务错误码的异常。
     *
     * @param code 业务错误码，由全局异常处理器写入统一响应体
     * @param message 可返回给前端的错误说明
     */
    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * 创建默认错误码为 400 的业务异常。
     *
     * @param message 可返回给前端的错误说明
     */
    public BusinessException(String message) {
        this(400, message);
    }
}
