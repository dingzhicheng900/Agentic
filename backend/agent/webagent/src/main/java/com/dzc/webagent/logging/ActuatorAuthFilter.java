package com.dzc.webagent.logging;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.stp.StpUtil;
import com.dzc.webagent.exception.ErrorCode;
import com.dzc.webagent.model.ApiResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Actuator 端点的登录校验：loggers / metrics 等要求登录，health 免登录。
 * 为什么要过滤器而不用拦截器：Actuator 端点由独立的 WebMvcEndpointHandlerMapping 处理，
 * 不经过 InterceptorRegistry——SaTokenConfig 里注册的 SaInterceptor 拦不到 /api/actuator/**（实测 200）。
 * 为什么敢在过滤器里调 StpUtil（AGENTS.md 提醒过顺序风险）：Sa-Token 的上下文过滤器
 * 以显式 order -104 注册在 /*（见 cn.dev33.satoken.spring.SaTokenContextRegister），
 * 本过滤器实现 Ordered 显式给 -100，比它晚、比其余默认过滤器早，顺序是确定的，不靠注册巧合。
 * 预检（OPTIONS）放行：本过滤器先于 CorsFilter（默认 LOWEST），拦截会让预检挂 401。
 * 错误体与 GlobalExceptionHandler 同形状（失败信封 + traceId），排障口径一致。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ActuatorAuthFilter extends OncePerRequestFilter implements Ordered {

    /** 早于其余默认过滤器、晚于 Sa-Token 上下文过滤器（-104） */
    public static final int ORDER = -100;

    private static final String ACTUATOR_PREFIX = "/api/actuator/";

    private final JsonMapper jsonMapper;

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (!uri.startsWith(ACTUATOR_PREFIX)) {
            return true; // 只管 actuator；业务接口由 SaInterceptor 拦截器校验
        }
        if (uri.equals(ACTUATOR_PREFIX + "health")) {
            return true; // 健康检查免登录（探活）
        }
        return HttpMethod.OPTIONS.matches(request.getMethod());
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        try {
            StpUtil.checkLogin();
            filterChain.doFilter(request, response);
        } catch (NotLoginException e) {
            writeUnauthorized(request, response);
        }
    }

    private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String traceId = MDC.get(RequestLogFilter.TRACE_ID_KEY);
        jsonMapper.writeValue(response.getOutputStream(),
                ApiResult.fail(ErrorCode.UNAUTHORIZED, ErrorCode.UNAUTHORIZED.getMessage(), traceId));
    }
}
