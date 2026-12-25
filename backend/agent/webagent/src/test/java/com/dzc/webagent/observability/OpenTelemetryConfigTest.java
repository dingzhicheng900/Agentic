package com.dzc.webagent.observability;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenTelemetryConfigTest {

    private OpenTelemetryConfig config;

    @AfterEach
    void resetGlobal() {
        if (config != null) {
            config.closeOwnedSdk();
        }
        GlobalOpenTelemetry.resetForTest();
    }

    @Test
    void disabledDoesNotRegisterGlobalSdk() {
        config = new OpenTelemetryConfig();

        var openTelemetry = config.webAgentOpenTelemetry(false, "webagent", "", "", noExporter());

        assertThat(GlobalOpenTelemetry.isSet()).isFalse();
        assertThat(openTelemetry).isSameAs(GlobalOpenTelemetry.getOrNoop());
    }

    @Test
    void enabledWithoutEndpointRegistersSdkWithoutNetworkExporter() {
        config = new OpenTelemetryConfig();

        config.webAgentOpenTelemetry(true, "webagent", "", "", noExporter());

        assertThat(GlobalOpenTelemetry.isSet()).isTrue();
        var span = GlobalOpenTelemetry.getTracer("test").spanBuilder("local").startSpan();
        span.end();
    }

    @Test
    void injectedExporterReceivesSanitizedSpan() {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        config = new OpenTelemetryConfig();
        config.webAgentOpenTelemetry(true, "webagent", "", "", exporter(exporter));

        var span = GlobalOpenTelemetry.getTracer("test").spanBuilder("chat").startSpan();
        span.setAttribute("webagent.session.id", "session-1");
        span.setAttribute("tool.input", "secret arguments");
        span.setAttribute("gen_ai.request.model", "test-model");
        span.recordException(new IllegalStateException("secret exception message"));
        span.setStatus(StatusCode.ERROR, "secret status description");
        span.end();

        assertThat(exporter.getFinishedSpanItems()).singleElement().satisfies(item -> {
            assertThat(item.getAttributes().get(AttributeKey.stringKey("webagent.session.id")))
                    .isEqualTo("session-1");
            assertThat(item.getAttributes().get(AttributeKey.stringKey("gen_ai.request.model")))
                    .isEqualTo("test-model");
            assertThat(item.getAttributes().get(AttributeKey.stringKey("tool.input"))).isNull();
            assertThat(item.getEvents()).isEmpty();
            assertThat(item.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(item.getStatus().getDescription()).isEmpty();
        });
    }

    @Test
    void existingGlobalSdkIsReusedAndNotClosed() {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                .build();
        OpenTelemetrySdk existing = OpenTelemetrySdk.builder().setTracerProvider(provider).build();
        GlobalOpenTelemetry.set(existing);
        config = new OpenTelemetryConfig();

        var reused = config.webAgentOpenTelemetry(true, "ignored", "", "", noExporter());
        config.closeOwnedSdk();

        assertThat(reused).isSameAs(GlobalOpenTelemetry.get());
        assertThat(GlobalOpenTelemetry.getTracer("test")).isSameAs(existing.getTracer("test"));
        GlobalOpenTelemetry.getTracer("test").spanBuilder("still-open").startSpan().end();
        assertThat(exporter.getFinishedSpanItems()).hasSize(1);
        existing.close();
    }

    @Test
    void normalizesCommonOtlpEndpoints() {
        assertThat(OpenTelemetryConfig.normalizeTraceEndpoint("http://collector:4318"))
                .isEqualTo("http://collector:4318/v1/traces");
        assertThat(OpenTelemetryConfig.normalizeTraceEndpoint("http://collector:4318/v1/"))
                .isEqualTo("http://collector:4318/v1/traces");
        assertThat(OpenTelemetryConfig.normalizeTraceEndpoint("http://collector:4318/v1/traces"))
                .isEqualTo("http://collector:4318/v1/traces");
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<SpanExporter> noExporter() {
        ObjectProvider<SpanExporter> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        return provider;
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<SpanExporter> exporter(SpanExporter exporter) {
        ObjectProvider<SpanExporter> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exporter);
        return provider;
    }
}
