package com.dzc.webagent.observability;

import io.opentelemetry.api.trace.SpanContext;

/** HTTP 请求传到 ChatService 的最小追踪信息；不携带消息正文或其他业务内容。 */
public record RequestTraceContext(String traceId, SpanContext spanContext) {

    public RequestTraceContext {
        spanContext = spanContext == null ? SpanContext.getInvalid() : spanContext;
    }

    public static RequestTraceContext disabled() {
        return new RequestTraceContext(null, SpanContext.getInvalid());
    }

    public boolean hasParent() {
        return spanContext.isValid();
    }
}
