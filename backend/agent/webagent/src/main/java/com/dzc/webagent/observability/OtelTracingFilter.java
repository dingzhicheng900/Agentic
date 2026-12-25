package com.dzc.webagent.observability;

import com.dzc.webagent.logging.RequestLogFilter;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 标准 W3C Trace Context 的 HTTP SERVER Span。
 *
 * <p>保留 {@link RequestLogFilter} 的 X-Trace-Id 语义，只额外输出 traceparent，并把旧 traceId
 * 写入 webagent.trace_id 属性。SSE 的 Span 跟随异步请求生命周期，而不是 filter 返回时提前结束。
 * 未注册全局 OTel 时只做一次状态检查后放行，不创建 Span 或追踪头。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class OtelTracingFilter extends OncePerRequestFilter {

    public static final String REQUEST_TRACE_ATTRIBUTE = "webagent.requestTraceContext";
    private static final String INSTRUMENTATION_NAME = "com.dzc.webagent";

    private static final TextMapGetter<HttpServletRequest> HTTP_GETTER = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(HttpServletRequest carrier) {
            Enumeration<String> names = carrier.getHeaderNames();
            return names == null ? List.of() : Collections.list(names);
        }

        @Override
        public String get(HttpServletRequest carrier, String key) {
            return carrier.getHeader(key);
        }
    };

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        if (!GlobalOpenTelemetry.isSet()) {
            filterChain.doFilter(request, response);
            return;
        }

        Context parent = GlobalOpenTelemetry.getPropagators().getTextMapPropagator()
                .extract(Context.current(), request, HTTP_GETTER);
        Span span = GlobalOpenTelemetry.getTracer(INSTRUMENTATION_NAME)
                .spanBuilder("HTTP " + request.getMethod())
                .setSpanKind(SpanKind.SERVER)
                .setParent(parent)
                .setAttribute("http.request.method", request.getMethod())
                .setAttribute("url.scheme", request.getScheme())
                .setAttribute("url.path", request.getRequestURI())
                .setAttribute("server.address", request.getServerName())
                .setAttribute("server.port", request.getServerPort())
                .setAttribute("network.protocol.version", request.getProtocol())
                .startSpan();

        String traceId = (String) request.getAttribute(RequestLogFilter.TRACE_ID_ATTRIBUTE);
        if (traceId != null) {
            span.setAttribute("webagent.trace_id", traceId);
        }
        request.setAttribute(REQUEST_TRACE_ATTRIBUTE, new RequestTraceContext(traceId, span.getSpanContext()));
        if (span.getSpanContext().isValid()) {
            response.setHeader("traceparent", traceparent(span));
        }

        AtomicBoolean ended = new AtomicBoolean();
        boolean asyncStarted = false;
        try (Scope ignored = span.makeCurrent()) {
            try {
                filterChain.doFilter(request, response);
                asyncStarted = request.isAsyncStarted();
                if (asyncStarted) {
                    request.getAsyncContext().addListener(new AsyncListener() {
                        @Override
                        public void onComplete(AsyncEvent event) {
                            end(span, request, response, ended, null);
                        }

                        @Override
                        public void onTimeout(AsyncEvent event) {
                            end(span, request, response, ended, new IllegalStateException("async request timeout"));
                        }

                        @Override
                        public void onError(AsyncEvent event) {
                            end(span, request, response, ended, event.getThrowable());
                        }

                        @Override
                        public void onStartAsync(AsyncEvent event) {
                            // 本应用没有二次 startAsync；若将来加入，需要重新挂监听器。
                        }
                    });
                }
            } catch (ServletException | IOException | RuntimeException e) {
                end(span, request, response, ended, e);
                throw e;
            }
        }
        if (!asyncStarted) {
            end(span, request, response, ended, null);
        }
    }

    private static String traceparent(Span span) {
        var context = span.getSpanContext();
        if (!context.isValid()) {
            return "00-00000000000000000000000000000000-0000000000000000-00";
        }
        return "00-" + context.getTraceId() + "-" + context.getSpanId() + "-" + context.getTraceFlags().asHex();
    }

    private static void end(Span span, HttpServletRequest request, HttpServletResponse response,
                            AtomicBoolean ended, Throwable error) {
        if (!ended.compareAndSet(false, true)) {
            return;
        }
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (route instanceof String pattern && !pattern.isBlank()) {
            span.setAttribute("http.route", pattern);
        }
        if (error != null) {
            span.recordException(error);
            span.setStatus(StatusCode.ERROR, "http request failed");
        } else if (response.getStatus() >= 500) {
            span.setStatus(StatusCode.ERROR, "http " + response.getStatus());
        } else {
            span.setStatus(StatusCode.OK);
        }
        span.setAttribute("http.response.status_code", response.getStatus());
        span.end();
    }
}
