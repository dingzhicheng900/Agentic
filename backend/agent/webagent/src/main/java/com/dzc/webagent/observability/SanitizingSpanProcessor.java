package com.dzc.webagent.observability;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.InstrumentationLibraryInfo;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;

import java.util.List;

/**
 * 在 exporter 之前清理 Span：属性按白名单过滤，异常事件与错误描述全部丢弃。
 *
 * <p>OTel Java 1.61 的 trace SDK 没有 metrics 那样的 View，因此用只读包装器在
 * {@link SpanProcessor#onEnd(ReadableSpan)} 边界转换数据，不修改原始 Span。</p>
 */
public final class SanitizingSpanProcessor implements SpanProcessor {

    private final SpanProcessor delegate;
    private final SpanAttributePolicy policy;

    public SanitizingSpanProcessor(SpanProcessor delegate) {
        this(delegate, new SpanAttributePolicy());
    }

    public SanitizingSpanProcessor(SpanProcessor delegate, SpanAttributePolicy policy) {
        this.delegate = delegate;
        this.policy = policy;
    }

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {
        delegate.onStart(parentContext, span);
    }

    @Override
    public boolean isStartRequired() {
        return delegate.isStartRequired();
    }

    @Override
    public void onEnd(ReadableSpan span) {
        delegate.onEnd(new FilteredReadableSpan(span, policy));
    }

    @Override
    public boolean isEndRequired() {
        return delegate.isEndRequired();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }

    @Override
    public CompletableResultCode forceFlush() {
        return delegate.forceFlush();
    }

    @Override
    public void close() {
        delegate.close();
    }

    private static final class FilteredReadableSpan implements ReadableSpan {

        private final ReadableSpan delegate;
        private final SpanAttributePolicy policy;
        private final Attributes attributes;

        private FilteredReadableSpan(ReadableSpan delegate, SpanAttributePolicy policy) {
            this.delegate = delegate;
            this.policy = policy;
            this.attributes = filterAttributes(delegate.getAttributes(), policy);
        }

        private static Attributes filterAttributes(Attributes source, SpanAttributePolicy policy) {
            if (source == null || source.isEmpty()) {
                return Attributes.empty();
            }
            return source.toBuilder()
                    .removeIf(key -> !policy.allows(key.getKey()))
                    .build();
        }

        @Override
        public SpanContext getSpanContext() {
            return delegate.getSpanContext();
        }

        @Override
        public SpanContext getParentSpanContext() {
            return delegate.getParentSpanContext();
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public SpanData toSpanData() {
            return new FilteredSpanData(delegate.toSpanData(), attributes);
        }

        @Override
        public InstrumentationLibraryInfo getInstrumentationLibraryInfo() {
            return delegate.getInstrumentationLibraryInfo();
        }

        @Override
        public InstrumentationScopeInfo getInstrumentationScopeInfo() {
            return delegate.getInstrumentationScopeInfo();
        }

        @Override
        public boolean hasEnded() {
            return delegate.hasEnded();
        }

        @Override
        public long getLatencyNanos() {
            return delegate.getLatencyNanos();
        }

        @Override
        public SpanKind getKind() {
            return delegate.getKind();
        }

        @Override
        public <T> T getAttribute(io.opentelemetry.api.common.AttributeKey<T> key) {
            return policy.allows(key.getKey()) ? delegate.getAttribute(key) : null;
        }

        @Override
        public Attributes getAttributes() {
            return attributes;
        }
    }

    private static final class FilteredSpanData implements SpanData {

        private final SpanData delegate;
        private final Attributes attributes;
        private final StatusData status;

        private FilteredSpanData(SpanData delegate, Attributes attributes) {
            this.delegate = delegate;
            this.attributes = attributes;
            StatusData original = delegate.getStatus();
            this.status = StatusData.create(
                    original == null ? StatusCode.UNSET : original.getStatusCode(), "");
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public SpanKind getKind() {
            return delegate.getKind();
        }

        @Override
        public SpanContext getSpanContext() {
            return delegate.getSpanContext();
        }

        @Override
        public SpanContext getParentSpanContext() {
            return delegate.getParentSpanContext();
        }

        @Override
        public StatusData getStatus() {
            return status;
        }

        @Override
        public long getStartEpochNanos() {
            return delegate.getStartEpochNanos();
        }

        @Override
        public Attributes getAttributes() {
            return attributes;
        }

        @Override
        public List<EventData> getEvents() {
            return List.of();
        }

        @Override
        public List<LinkData> getLinks() {
            return List.of();
        }

        @Override
        public long getEndEpochNanos() {
            return delegate.getEndEpochNanos();
        }

        @Override
        public boolean hasEnded() {
            return delegate.hasEnded();
        }

        @Override
        public int getTotalRecordedEvents() {
            return 0;
        }

        @Override
        public int getTotalRecordedLinks() {
            return 0;
        }

        @Override
        public int getTotalAttributeCount() {
            return attributes.size();
        }

        @Override
        public InstrumentationLibraryInfo getInstrumentationLibraryInfo() {
            return delegate.getInstrumentationLibraryInfo();
        }

        @Override
        public InstrumentationScopeInfo getInstrumentationScopeInfo() {
            return delegate.getInstrumentationScopeInfo();
        }

        @Override
        public Resource getResource() {
            return delegate.getResource();
        }
    }
}
