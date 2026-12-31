package com.dzc.webagent.web;

import com.dzc.webagent.model.ApiResult;
import org.jspecify.annotations.NonNull;
import org.reactivestreams.Publisher;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractJacksonHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * 统一响应包装：把 Controller 的返回体自动包成 ApiResult 信封，Controller 不认识 ApiResult。
 * 三条限定（supports）：
 * 1. 只包 @Controller 标注的类（@RestController 元注解含 @Controller）——@RestControllerAdvice 自带 @ResponseBody，
 *    GlobalExceptionHandler 里不带 HttpServletResponse 的方法也会进返回值处理链，不能被包成成功信封；
 * 2. 只对 Jackson 3 转换器生效（本项目 JSON 输出唯一通道）；
 * 3. 流式返回不碰：/api/agui 的 Flux<ServerSentEvent> 帧体是 AG-UI 事件 JSON，不能包成信封。
 * Framework 7.1 下 void 方法在 Accept 含 JSON 时也会走到 beforeBodyWrite（body 为 null），
 * 所以无返回体接口同样产出 {"code":"OK","message":"ok","data":null}。
 */
@RestControllerAdvice(basePackages = "com.dzc.webagent")
public class ApiResultAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, @NonNull Class<? extends HttpMessageConverter<?>> converterType) {
        return AnnotatedElementUtils.hasAnnotation(returnType.getContainingClass(), Controller.class)
                && AbstractJacksonHttpMessageConverter.class.isAssignableFrom(converterType)
                && !isStreaming(returnType);
    }

    @Override
    public Object beforeBodyWrite(Object body, @NonNull MethodParameter returnType, @NonNull MediaType selectedContentType,
                                  @NonNull Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  @NonNull ServerHttpRequest request, @NonNull ServerHttpResponse response) {
        return body == null ? ApiResult.ok() : ApiResult.ok(body);
    }

    /** 流式返回类型：SSE / 异步写出都不经信封 */
    private static boolean isStreaming(MethodParameter returnType) {
        Class<?> type = returnType.getParameterType();
        return Publisher.class.isAssignableFrom(type)
                || SseEmitter.class.isAssignableFrom(type)
                || ResponseBodyEmitter.class.isAssignableFrom(type)
                || StreamingResponseBody.class.isAssignableFrom(type);
    }
}
