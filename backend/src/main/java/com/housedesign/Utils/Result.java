package com.housedesign.Utils;

import lombok.Data;

/**
 * 接口统一响应体：业务状态码、提示信息和泛型数据。
 *
 * @param <T> 响应数据类型；无数据时通常使用 {@code Void}
 */
@Data
public class Result<T> {
    /** 成功或业务处理携带的响应数据，无数据时为 null */
    private T data;
    /** 面向调用方的结果说明，成功时为 success */
    private String message;
    /** 业务状态码，200 表示成功，其他值由具体业务错误约定 */
    private int code;//

    /**
     * 创建带数据的成功响应，code=200、message=success。
     *
     * @param data 要返回的业务数据，可为 null
     * @param <T> 响应数据类型
     * @return 已填充成功状态和数据的统一响应
     */
    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<T>();
        result.data = data;
        result.message = "success";
        result.code = 200;
        return result;
    }

    /**
     * 创建不带数据的成功响应，code=200、message=success、data=null。
     *
     * @param <T> 响应数据类型
     * @return 无响应数据的成功结果
     */
    public static <T> Result<T> success() {
        Result<T> result = new Result<T>();
        result.message = "success";
        result.code = 200;
        return result;
    }

    /**
     * 创建指定业务错误码和提示信息的错误响应，data 保持 null。
     *
     * @param code 业务错误码，例如 400、401、404、429 或 500
     * @param message 可展示给调用方的错误说明
     * @param <T> 响应数据类型
     * @return 填充错误码和错误信息的统一响应
     */
    public static <T> Result<T> error(int code, String message) {
        Result<T> result = new Result<T>();
        result.code = code;
        result.message = message;
        return result;
    }

    /**
     * 仅设置错误提示的响应工厂；本实现不设置 code，因此 code 为 int 默认值 0。
     *
     * @param message 错误提示信息
     * @param <T> 响应数据类型
     * @return message 已填充、code=0、data=null 的响应对象
     */
    public static <T> Result<T> error(String message) {
        Result<T> result = new Result<T>();
        result.message = message;
        return result;
    }
}
