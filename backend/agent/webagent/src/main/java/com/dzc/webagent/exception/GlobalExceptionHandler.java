package com.dzc.webagent.exception;

import cn.dev33.satoken.exception.NotLoginException;
import io.agentscope.core.util.JsonException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import com.dzc.webagent.logging.RequestLogFilter;
import com.dzc.webagent.model.ApiResult;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

/**
 * 统一错误响应：ApiResult 失败信封（code=ErrorCode 枚举名、message=可直接展示的中文文案、data=null、traceId），
 * HTTP 状态码语义照旧。错误体直接写进响应、不做内容协商：AG-UI 客户端请求 /api/agui 时只声明
 * Accept: text/event-stream，走协商的话 JSON 写不出去，异常处理器自己会失败，4xx 就变成了 500。
 * 客户端错误（4xx）不额外打日志——访问日志已记录状态码，排障靠失败体里的 traceId 反查访问行。
 * 注意：本类虽是 @RestControllerAdvice，但返回值处理不经过 ApiResultAdvice（它只包 @Controller 标注的类）。
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    /** Boot 4 默认的 Jackson 3 mapper */
    private final JsonMapper jsonMapper;

    /** 处理未登录异常；示例：未带 token 请求 /api/sessions → 401 UNAUTHORIZED。 */
    @ExceptionHandler(NotLoginException.class)
    public void notLogin(NotLoginException e, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        write(request, response, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, ErrorCode.UNAUTHORIZED.getMessage());
    }

    /** 处理请求体校验失败；示例：username 为空 → 400 INVALID_PARAMETER，并返回校验文案。 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public void invalidBody(MethodArgumentNotValidException e, HttpServletRequest request,
                            HttpServletResponse response) throws IOException {
        String message = e.getBindingResult().getFieldErrors().stream()
                .flatMap(fieldError -> Stream.ofNullable(fieldError.getDefaultMessage()))
                .findFirst()
                .orElseGet(ErrorCode.INVALID_PARAMETER::getMessage);
        write(request, response, HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PARAMETER, message);
    }

    /** 处理非法 JSON 请求体；示例：请求体为 `{` → 400 INVALID_PARAMETER。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public void unreadableBody(HttpMessageNotReadableException e, HttpServletRequest request,
                               HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PARAMETER, "请求体不是合法的 JSON");
    }

    /** 处理缺少请求参数；示例：缺少 id 参数 → 400 INVALID_PARAMETER。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public void missingParameter(MissingServletRequestParameterException e, HttpServletRequest request,
                                 HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PARAMETER, null);
    }

    /** 处理请求参数类型不匹配；示例：id=abc 转 UUID 失败 → 400 INVALID_PARAMETER。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public void typeMismatch(MethodArgumentTypeMismatchException e, HttpServletRequest request,
                             HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PARAMETER, null);
    }

    /** 处理方法参数校验失败；示例：Controller 方法参数违反 @Size → 400 INVALID_PARAMETER。 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public void handlerValidation(HandlerMethodValidationException e, HttpServletRequest request,
                                  HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PARAMETER, null);
    }

    /** 处理 AG-UI 请求体解析失败；示例：缺少 runId → 400 INVALID_RUN_INPUT。 */
    @ExceptionHandler(JsonException.class)
    public void invalidRunInput(JsonException e, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        write(request, response, HttpStatus.BAD_REQUEST, ErrorCode.INVALID_RUN_INPUT, null);
    }

    /** 处理业务异常；示例：抛出 BizException → 返回其状态码、错误码和 message。 */
    @ExceptionHandler(BizException.class)
    public void biz(BizException e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        write(request, response, e.getCode().getStatus(), e.getCode(), e.getMessage());
    }

    /** 处理请求方法不支持；示例：POST /api/health → 405 METHOD_NOT_ALLOWED。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public void methodNotSupported(HttpRequestMethodNotSupportedException e, HttpServletRequest request,
                                   HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.METHOD_NOT_ALLOWED, null);
    }

    /** 处理请求媒体类型不支持；示例：请求体声明 text/plain → 415 UNSUPPORTED_MEDIA_TYPE。 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public void mediaTypeNotSupported(HttpMediaTypeNotSupportedException e, HttpServletRequest request,
                                      HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.UNSUPPORTED_MEDIA_TYPE, null);
    }

    /** 处理客户端断开；示例：SSE 客户端断开 → 仅记录 debug 日志，不写响应。 */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void clientDisconnected(AsyncRequestNotUsableException e) {
        log.debug("客户端已断开连接：{}", e.getMessage());
    }

    /** 处理请求路径不存在；示例：GET /api/not-exist → 404 ENDPOINT_NOT_FOUND。 */
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public void notFound(Exception e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        write(request, response, HttpStatus.NOT_FOUND, ErrorCode.ENDPOINT_NOT_FOUND, null);
    }

    /** 处理兜底异常；示例：空指针异常 → 500 INTERNAL_ERROR，并记录 error 日志。 */
    @ExceptionHandler(Exception.class)
    public void other(Exception e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.error("未处理异常", e);
        write(request, response, HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, null);
    }

    /** 写出统一失败 JSON；示例：write(..., BAD_REQUEST, INVALID_PARAMETER, "参数错误") → 失败信封。 */
    private void write(HttpServletRequest request, HttpServletResponse response,
                       HttpStatus status, ErrorCode code, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        jsonMapper.writeValue(response.getOutputStream(),
                ApiResult.fail(code, message != null ? message : code.getMessage(), traceId(request)));
    }

    /** 获取 traceId；示例：优先取请求属性，缺失时取 MDC 中的 traceId。 */
    private static String traceId(HttpServletRequest request) {
        String traceId = request == null ? null : (String) request.getAttribute(RequestLogFilter.TRACE_ID_ATTRIBUTE);
        return traceId != null ? traceId : MDC.get(RequestLogFilter.TRACE_ID_KEY);
    }
}
