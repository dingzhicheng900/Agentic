package com.dzc.webagent.observability;

import com.dzc.webagent.logging.RequestLogFilter;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OtelTracingFilterTest {

    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private OpenTelemetryConfig config;
    private OtelTracingFilter filter;

    @BeforeEach
    void setUp() {
        GlobalOpenTelemetry.resetForTest();
        config = new OpenTelemetryConfig();
        config.webAgentOpenTelemetry(true, "webagent", "", "", exporter(exporter));
        filter = new OtelTracingFilter();
    }

    @AfterEach
    void tearDown() {
        config.closeOwnedSdk();
        GlobalOpenTelemetry.resetForTest();
    }

    @Test
    void createsServerSpanAndKeepsApplicationTraceId() throws Exception {
        MockHttpServletRequest request = request();
        request.setAttribute(RequestLogFilter.TRACE_ID_ATTRIBUTE, "app-trace-1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        String traceparent = response.getHeader("traceparent");
        assertThat(traceparent).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
        assertThat(exporter.getFinishedSpanItems()).singleElement().satisfies(span -> {
            assertThat(span.getName()).isEqualTo("HTTP GET");
            assertThat(span.getAttributes().get(AttributeKey.stringKey("webagent.trace_id")))
                    .isEqualTo("app-trace-1");
            assertThat(span.getAttributes().get(AttributeKey.stringKey("http.request.method")))
                    .isEqualTo("GET");
            assertThat(span.getAttributes().get(AttributeKey.stringKey("url.path")))
                    .isEqualTo("/api/actuator/health");
            assertThat(span.getAttributes().get(AttributeKey.stringKey("http.route"))).isNull();
        });
        RequestTraceContext trace = (RequestTraceContext) request.getAttribute(
                OtelTracingFilter.REQUEST_TRACE_ATTRIBUTE);
        assertThat(trace.hasParent()).isTrue();
        assertThat(trace.spanContext().getTraceId()).isEqualTo(traceparent.substring(3, 35));
    }

    @Test
    void recordsMatchedRouteTemplateWithoutChangingSpanName() throws Exception {
        MockHttpServletRequest request = request("GET", "/api/sessions/session-1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> req.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/sessions/{id}"));

        assertThat(exporter.getFinishedSpanItems()).singleElement().satisfies(span -> {
            assertThat(span.getName()).isEqualTo("HTTP GET");
            assertThat(span.getAttributes().get(AttributeKey.stringKey("url.path")))
                    .isEqualTo("/api/sessions/session-1");
            assertThat(span.getAttributes().get(AttributeKey.stringKey("http.route")))
                    .isEqualTo("/api/sessions/{id}");
        });
    }

    @Test
    void extractsIncomingTraceparent() throws Exception {
        MockHttpServletRequest request = request();
        request.addHeader("traceparent", "00-11111111111111111111111111111111-2222222222222222-01");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(exporter.getFinishedSpanItems()).singleElement().satisfies(span -> {
            assertThat(span.getTraceId()).isEqualTo("11111111111111111111111111111111");
            assertThat(span.getParentSpanId()).isEqualTo("2222222222222222");
        });
    }

    @Test
    void doesNotRecordQueryStringOrHeaders() throws Exception {
        MockHttpServletRequest request = request();
        request.setQueryString("token=secret-query");
        request.addHeader("Authorization", "Bearer secret-header");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(exporter.getFinishedSpanItems()).singleElement().satisfies(span ->
                assertThat(span.getAttributes().asMap().toString()).doesNotContain("secret"));
    }

    @Test
    void asyncSpanEndsOnceOnComplete() throws Exception {
        MockHttpServletRequest request = request();
        request.setAsyncSupported(true);
        request.startAsync();
        MockAsyncContext asyncContext = (MockAsyncContext) request.getAsyncContext();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> req.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/agui"));
        assertThat(exporter.getFinishedSpanItems()).isEmpty();

        AsyncEvent event = new AsyncEvent(asyncContext);
        for (AsyncListener listener : asyncContext.getListeners()) {
            listener.onComplete(event);
            listener.onComplete(event);
        }

        assertThat(exporter.getFinishedSpanItems()).singleElement().satisfies(span ->
                assertThat(span.getAttributes().get(AttributeKey.stringKey("http.route")))
                        .isEqualTo("/api/agui"));
    }

    private static MockHttpServletRequest request() {
        return request("GET", "/api/actuator/health");
    }

    private static MockHttpServletRequest request(String method, String requestUri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, requestUri);
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(18080);
        return request;
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<SpanExporter> exporter(SpanExporter exporter) {
        ObjectProvider<SpanExporter> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exporter);
        return provider;
    }
}
