package com.cyberpet.exception;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.concurrent.TimeoutException;

/**
 * 全局异常处理器。
 *
 * <p>拦截所有 Controller 层抛出的未捕获异常，统一返回
 * {@link ApiResponse} 格式的 JSON 响应体（code + message + data），
 * 杜绝后端向前端暴露 500 错误堆栈。</p>
 *
 * <p>按异常类型分方法处理：
 * <ul>
 *   <li>业务异常（参数校验、认证失败等）→ 返回对应 4xx 状态码 + 友好提示</li>
 *   <li>系统异常（未预期的 RuntimeException）→ 返回 500 + 通用提示 + 后端日志记录</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ==================== 4xx 客户端异常 ====================

    /**
     * 参数校验失败（缺少必填参数）。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleMissingParam(MissingServletRequestParameterException e) {
        return ApiResponse.fail(400, "缺少必要参数: " + e.getParameterName());
    }

    /**
     * 参数类型转换失败。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ApiResponse.fail(400, "参数类型错误: " + e.getName());
    }

    /**
     * 请求体不可读（JSON 格式错误）。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleNotReadable(HttpMessageNotReadableException e) {
        return ApiResponse.fail(400, "请求体格式错误，请检查 JSON 结构");
    }

    /**
     * 请求方法不支持（GET 调了 POST 等）。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public ApiResponse<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ApiResponse.fail(405, "不支持的请求方法: " + e.getMethod());
    }

    /**
     * Content-Type 不支持。
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    @ResponseStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
    public ApiResponse<Void> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return ApiResponse.fail(415, "不支持的媒体类型");
    }

    /**
     * 文件上传超限。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public ApiResponse<Void> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        return ApiResponse.fail(413, "上传文件过大");
    }

    /**
     * 静态资源不存在（Spring 6.1+ 不再抛 500，改为 NoResourceFoundException）。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiResponse<Void> handleNoResource(NoResourceFoundException e) {
        return ApiResponse.fail(404, "资源不存在: " + e.getResourcePath());
    }

    // ==================== 认证 / 鉴权异常 ====================

    /**
     * JWT Token 过期。
     */
    @ExceptionHandler(ExpiredJwtException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ApiResponse<Void> handleJwtExpired(ExpiredJwtException e) {
        return ApiResponse.fail(401, "Token 已过期，请重新登录");
    }

    /**
     * JWT Token 无效（签名错误、格式不对等）。
     */
    @ExceptionHandler(JwtException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ApiResponse<Void> handleJwtInvalid(JwtException e) {
        return ApiResponse.fail(401, "Token 无效");
    }

    /**
     * Spring Security 认证失败（未登录）。
     */
    @ExceptionHandler(AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ApiResponse<Void> handleAuthFailed(AuthenticationException e) {
        return ApiResponse.fail(401, "认证失败，请先登录");
    }

    /**
     * 权限不足。
     */
    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ApiResponse<Void> handleAccessDenied(AccessDeniedException e) {
        return ApiResponse.fail(403, "权限不足");
    }

    // ==================== 5xx 服务器异常 ====================

    /**
     * 超时异常（LLM 调用、数据库等）。
     */
    @ExceptionHandler(TimeoutException.class)
    @ResponseStatus(HttpStatus.GATEWAY_TIMEOUT)
    public ApiResponse<Void> handleTimeout(TimeoutException e) {
        log.error("服务调用超时", e);
        return ApiResponse.fail(504, "服务响应超时，请稍后重试");
    }

    /**
     * 非法参数（业务层抛出的 IllegalArgumentException）。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleIllegalArg(IllegalArgumentException e) {
        return ApiResponse.fail(400, e.getMessage());
    }

    /**
     * 兜底异常处理器 —— 所有未被上述处理器捕获的异常统一走这里。
     * 前端只看到友好的通用提示，详细堆栈仅记录在服务端日志中。
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ApiResponse<Void> handleAll(Exception e) {
        log.error("未捕获的服务器内部异常", e);
        return ApiResponse.fail(500, "服务器开小差了，请稍后重试");
    }
}
