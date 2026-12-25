package com.dzc.webagent.observability;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporterBuilder;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SdkTracerProviderBuilder;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenTelemetry SDK 进程级装配。
 *
 * <p>默认关闭；只有显式开启且配置了 OTLP endpoint 时才创建网络 exporter。测试可注入
 * {@link SpanExporter}（例如 in-memory exporter），不会连接外部服务。</p>
 */
@Slf4j
@Configuration
public class OpenTelemetryConfig {

    private static final Object GLOBAL_LOCK = new Object();
    private static final String LIFECYCLE_TRACER = "com.dzc.webagent.lifecycle";

    private OpenTelemetrySdk ownedSdk;

    @Bean(name = "webAgentOpenTelemetry")
    public OpenTelemetry webAgentOpenTelemetry(
            @Value("${webagent.otel.enabled:false}") boolean enabled,
            @Value("${webagent.otel.service-name:webagent}") String serviceName,
            @Value("${webagent.otel.exporter-endpoint:}") String endpoint,
            @Value("${webagent.otel.exporter-authorization:}") String authorization,
            ObjectProvider<SpanExporter> spanExporters) {
        synchronized (GLOBAL_LOCK) {
            if (GlobalOpenTelemetry.isSet()) {
                log.info("复用已注册的 GlobalOpenTelemetry");
                return GlobalOpenTelemetry.get();
            }
            if (!enabled) {
                return GlobalOpenTelemetry.getOrNoop();
            }

            Resource resource = Resource.getDefault().merge(Resource.create(Attributes.of(
                    AttributeKey.stringKey("service.name"),
                    serviceName == null || serviceName.isBlank() ? "webagent" : serviceName)));
            SdkTracerProviderBuilder providerBuilder = SdkTracerProvider.builder().setResource(resource);

            SpanProcessor processor = spanProcessor(spanExporters.getIfAvailable(), endpoint, authorization);
            if (processor != null) {
                providerBuilder.addSpanProcessor(new SanitizingSpanProcessor(processor));
                log.info("OpenTelemetry tracing 已启用，Span 将按白名单导出");
            } else {
                log.info("OpenTelemetry tracing 已启用，但未配置 exporter；Span 不外发");
            }

            SdkTracerProvider tracerProvider = providerBuilder.build();
            OpenTelemetrySdk sdk = OpenTelemetrySdk.builder()
                    .setTracerProvider(tracerProvider)
                    .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                    .buildAndRegisterGlobal();
            ownedSdk = sdk;
            return sdk;
        }
    }

    private static SpanProcessor spanProcessor(SpanExporter testExporter, String endpoint, String authorization) {
        if (testExporter != null) {
            return SimpleSpanProcessor.create(testExporter);
        }
        if (endpoint == null || endpoint.isBlank()) {
            return null;
        }
        OtlpHttpSpanExporterBuilder exporterBuilder = OtlpHttpSpanExporter.builder()
                .setEndpoint(normalizeTraceEndpoint(endpoint));
        if (authorization != null && !authorization.isBlank()) {
            exporterBuilder.addHeader("Authorization", authorization);
        }
        return BatchSpanProcessor.builder(exporterBuilder.build()).build();
    }

    /** 同时接受 collector base、/v1 和完整 /v1/traces 三种常见配置。 */
    static String normalizeTraceEndpoint(String endpoint) {
        String normalized = endpoint.trim().replaceAll("/+$", "");
        if (normalized.endsWith("/v1/traces")) {
            return normalized;
        }
        if (normalized.endsWith("/v1")) {
            return normalized + "/traces";
        }
        return normalized + "/v1/traces";
    }

    @PreDestroy
    void closeOwnedSdk() {
        OpenTelemetrySdk sdk = ownedSdk;
        ownedSdk = null;
        if (sdk == null) {
            return;
        }
        // GlobalOpenTelemetry 会包一层 obfuscating proxy；用同一 provider 返回的 tracer 身份判断归属。
        boolean ownsGlobal = GlobalOpenTelemetry.getTracer(LIFECYCLE_TRACER)
                == sdk.getTracer(LIFECYCLE_TRACER);
        sdk.close();
        if (ownsGlobal) {
            GlobalOpenTelemetry.resetForTest();
        }
    }
}
