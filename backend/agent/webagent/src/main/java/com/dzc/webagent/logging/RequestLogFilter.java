package com.dzc.webagent.logging;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 请求访问日志 + traceId：一行一个请求「请求完成 {method} {path} {status} {耗时}ms」。
 * 排在过滤器链最前（HIGHEST_PRECEDENCE，CorsFilter 是无序 @Bean = LOWEST）：
 * 被 CORS 拒绝的请求也带 traceId 与访问行。不记录请求体与查询串（登录体有密码）。
 *
 * traceId：请求头 X-Trace-Id 匹配 ^[0-9A-Za-z_-]{1,64}$ 时沿用（限字符集防日志注入），否则生成
 * 32 位 hex；写进 MDC（键 traceId）、请求属性（供异常处理器与 AsyncListener 取用）、响应头 X-Trace-Id。
 * 配合 UserContextInterceptor，请求线程的日志行是 [traceId,userId]（application.yml 的 logging.pattern.level）。
 *
 * 流式请求（SSE）：chain.doFilter 返回时 async 已开始，访问行由 AsyncListener.onComplete 在流真正结束时记
 * （带「（异步流）」标记与真实耗时）；同步请求直接在 finally 里记。状态码 ≥ 500 打 WARN
 * （5xx 的堆栈已由 GlobalExceptionHandler 打 ERROR）。finally 里 MDC.clear()：虚拟线程不复用，不留脏数据。
 *
 * ERROR 派发不再进入（shouldNotFilterErrorDispatch，Framework 默认即 true，这里显式声明是刻意依赖）：
 * 避免容器错误页派发时重复生成 traceId、重复记访问行；异步派发同理由父类默认跳过。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    /** 请求头与响应头名 */
    public static final String TRACE_HEADER = "X-Trace-Id";

    /** MDC 键：日志 pattern 里 %X{traceId} / %X{userId} 取的就是这两个键 */
    public static final String TRACE_ID_KEY = "traceId";
    public static final String USER_ID_KEY = "userId";

    /** 请求属性键：异常处理器（无 MDC 的回调线程）从这里取 traceId / userId */
    public static final String TRACE_ID_ATTRIBUTE = "webagent.traceId";
    public static final String USER_ID_ATTRIBUTE = "webagent.userId";

    /** 外部 traceId 的合法形态：字母数字下划线连字符，1-64 位 */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[0-9A-Za-z_-]{1,64}$");

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        long start = System.currentTimeMillis();
        String traceId = resolveTraceId(request);
        MDC.put(TRACE_ID_KEY, traceId);
        request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
        response.setHeader(TRACE_HEADER, traceId);

        boolean asyncStarted = false;
        try {
            filterChain.doFilter(request, response);
            asyncStarted = request.isAsyncStarted();
            if (asyncStarted) {
                // SSE 等异步流：等流真正结束（onComplete，容器线程）再记访问行，耗时才是流时长
                request.getAsyncContext().addListener(new AsyncListener() {
                    @Override
                    public void onComplete(AsyncEvent event) {
                        logAccess(request, response, start, "（异步流）");
                    }

                    @Override
                    public void onTimeout(AsyncEvent event) {
                        // request-timeout=0 不超时；万一发生，onComplete 随后仍会触发并记访问行
                        log.debug("异步请求超时：{}", request.getRequestURI());
                    }

                    @Override
                    public void onError(AsyncEvent event) {
                        log.debug("异步请求出错：{} {}", request.getRequestURI(),
                                event.getThrowable() == null ? "" : event.getThrowable().toString());
                    }

                    @Override
                    public void onStartAsync(AsyncEvent event) {
                        // 下一次 startAsync 会清掉本 listener，由新的调用方注册；本应用没有二次 startAsync
                    }
                });
            }
        } finally {
            if (!asyncStarted) {
                logAccess(request, response, start, "");
            }
            MDC.clear();
        }
    }

    /** 客户端带了合法 traceId 就沿用（跨服务串联），否则自生成 */
    private static String resolveTraceId(HttpServletRequest request) {
        String incoming = request.getHeader(TRACE_HEADER);
        return incoming != null && SAFE_TRACE_ID.matcher(incoming).matches()
                ? incoming
                : UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 访问行。onComplete 跑在容器线程上没有 MDC：先把请求属性里的 traceId / userId 临时放进 MDC，
     * 记完恢复原状（同步路径本来就带着，恢复逻辑等价于原样保留）。
     */
    private static void logAccess(HttpServletRequest request, HttpServletResponse response,
                                  long start, String streamSuffix) {
        String prevTraceId = MDC.get(TRACE_ID_KEY);
        String prevUserId = MDC.get(USER_ID_KEY);
        try {
            String traceId = (String) request.getAttribute(TRACE_ID_ATTRIBUTE);
            String userId = (String) request.getAttribute(USER_ID_ATTRIBUTE);
            if (traceId != null) {
                MDC.put(TRACE_ID_KEY, traceId);
            }
            if (userId != null) {
                MDC.put(USER_ID_KEY, userId);
            }
            long cost = System.currentTimeMillis() - start;
            int status = response.getStatus();
            if (status >= 500) {
                log.warn("请求完成 {} {} {} {}ms{}", request.getMethod(), request.getRequestURI(), status, cost,
                        streamSuffix);
            } else {
                log.info("请求完成 {} {} {} {}ms{}", request.getMethod(), request.getRequestURI(), status, cost,
                        streamSuffix);
            }
        } finally {
            restore(TRACE_ID_KEY, prevTraceId);
            restore(USER_ID_KEY, prevUserId);
        }
    }

    private static void restore(String key, String previous) {
        if (previous != null) {
            MDC.put(key, previous);
        } else {
            MDC.remove(key);
        }
    }
}
