package com.housedesign.common;

import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.housedesign.Utils.Result;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;

/**
 * 全局异常处理器：把未捕获的异常统一转换为 Result 响应，
 * 避免直接暴露 500 错误页 / 堆栈给前端。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 将业务异常转换为其携带错误码对应的统一响应。
     *
     * @param e 包含业务错误码和可展示信息的异常
     * @return code 与异常业务码一致、data 为空的统一响应；HTTP 状态通常仍为 200
     */
    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusiness(BusinessException e) {
        log.warn("业务异常：code={}, message={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /**
     * 处理参数非法异常并统一返回 400。
     *
     * @param e 参数异常，其消息作为前端提示
     * @return code=400 的统一错误响应
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public Result<Void> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("参数非法：{}", e.getMessage());
        return Result.error(400, e.getMessage());
    }

    /**
     * 处理 {@code @RequestBody} 上的 Bean Validation 校验失败。
     *
     * @param e 包含字段校验结果的异常
     * @return code=400，message 为各字段错误原因拼接文本
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Void> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String message = formatFieldErrors(e.getBindingResult());
        log.warn("请求体参数校验失败：{}", message);
        return Result.error(400, message);
    }

    /**
     * 处理表单方式的参数绑定或校验失败（非 {@code @RequestBody}）。
     *
     * @param e 包含表单字段校验结果的异常
     * @return code=400，message 为字段错误原因拼接文本
     */
    @ExceptionHandler(BindException.class)
    public Result<Void> handleBindException(BindException e) {
        String message = formatFieldErrors(e.getBindingResult());
        log.warn("表单参数校验失败：{}", message);
        return Result.error(400, message);
    }

    /**
     * 处理缺少必填请求参数的异常。
     *
     * @param e 可取得缺失参数名的异常
     * @return code=400，并在 message 中指出缺失的参数名
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public Result<Void> handleMissingParam(MissingServletRequestParameterException e) {
        log.warn("缺少必要参数：{}", e.getParameterName());
        return Result.error(400, "缺少必要参数：" + e.getParameterName());
    }

    /**
     * 处理请求体 JSON 格式错误、为空或无法反序列化的异常。
     *
     * @param e 请求消息读取异常，仅用于日志，不向前端暴露解析细节
     * @return code=400 的通用数据格式错误响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public Result<Void> handleHttpMessageNotReadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败：{}", e.getMessage());
        return Result.error(400, "请求数据格式错误，请检查输入内容");
    }

    /**
     * 处理上传文件超过大小限制的异常。
     *
     * @param e 上传大小超限异常，仅用于日志
     * @return code=400，提示图片不能超过 20MB
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> handleMaxUploadSize(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制：{}", e.getMessage());
        return Result.error(400, "图片大小不能超过 20MB");
    }

    /**
     * 处理 {@code @Validated} 方法级约束校验失败，例如 RequestParam 或 PathVariable 上的约束。
     *
     * @param e 包含一个或多个约束违规信息的异常
     * @return code=400，message 以中文分号连接所有违规原因；无明细时使用兜底文案
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<Void> handleConstraintViolation(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("；"));
        log.warn("方法参数校验失败：{}", message);
        return Result.error(400, message.isBlank() ? "参数校验失败" : message);
    }

    /**
     * 把校验结果中的字段错误拼成 "字段：原因；字段：原因"。
     * 无明细时返回兜底文案，保证前端一定能收到可读提示。
     *
     * @param bindingResult 请求绑定或校验结果，可为 null
     * @return 拼接后的字段错误说明；没有错误明细时返回“参数校验失败”
     */
    private String formatFieldErrors(BindingResult bindingResult) {
        if (bindingResult == null || !bindingResult.hasErrors()) {
            return "参数校验失败";
        }
        return bindingResult.getFieldErrors().stream()
                .map(this::formatOneFieldError)
                .collect(Collectors.joining("；"));
    }

    /**
     * 格式化单条字段错误，默认提示缺失时使用“输入不合法”。
     *
     * @param fieldError 字段级校验错误
     * @return “字段名：错误原因”格式的文本
     */
    private String formatOneFieldError(FieldError fieldError) {
        String reason = fieldError.getDefaultMessage();
        return fieldError.getField() + "：" + (reason == null ? "输入不合法" : reason);
    }

    /**
     * 请求的资源或路径不存在：返回标准 404，而非落入 500。
     * 用 warn 即可，避免缺失资源这类常见情况刷成 error 日志。
     *
     * @param e 包含未找到资源路径的异常
     * @return code=404、message 为“资源不存在”的统一响应；HTTP 状态同为 404
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleNoResourceFound(NoResourceFoundException e) {
        log.warn("资源不存在：{}", e.getResourcePath());
        return Result.error(404, "资源不存在");
    }

    /**
     * 兜底处理未被其他处理器捕获的异常：记录完整服务端堆栈，返回 500，不暴露内部细节。
     *
     * @param e 未预期的系统异常
     * @return code=500、提示服务器内部错误的统一响应
     */
    @ExceptionHandler(Exception.class)
    public Result<Void> handleOther(Exception e) {
        log.error("系统异常", e);
        return Result.error(500, "服务器内部错误，请稍后重试");
    }
}
