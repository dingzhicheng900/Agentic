package com.dzc.a2aagents.protocol100;

import com.google.gson.JsonObject;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageResponse;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.util.sse.SseFormatter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.A2AMethods;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.InternalError;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.callContext;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.envelopeMethod;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.errorToJson;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.extractId;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.parseEnvelope;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.toJson;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.toSendMessage;
import static com.dzc.a2aagents.protocol100.A2a100JsonRpcSupport.toSendStreamingMessage;

/** A2A 1.0 JSONRPC 端点与 AgentCard 发现地址，仅在 a2a.protocol=1.0 时装配。 */
@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "a2a", name = "protocol", havingValue = "1.0")
public class A2a100Controller {

    private static final MediaType SSE_MEDIA_TYPE = new MediaType("text", "event-stream", StandardCharsets.UTF_8);

    private final JSONRPCHandler handler;
    private final AgentCard agentCard;

    @GetMapping(value = "/.well-known/agent-card.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public String agentCard() {
        return toJson(agentCard);
    }

    @PostMapping("/a2a")
    public ResponseBodyEmitter a2a(@RequestBody String body,
            @RequestHeader(value = "A2A-Version", required = false) String a2aVersion,
            HttpServletResponse response) throws IOException {
        Object id = null;
        boolean streaming = false;
        try {
            JsonObject envelope = parseEnvelope(body);
            id = extractId(envelope);
            String method = envelopeMethod(envelope);
            streaming = A2AMethods.SEND_STREAMING_MESSAGE_METHOD.equals(method);
            if (streaming) {
                SendStreamingMessageRequest request = toSendStreamingMessage(envelope);
                return stream(request, callContext(a2aVersion, true), response);
            }
            SendMessageRequest request = toSendMessage(envelope);
            writeJson(response, toJson(handler.onMessageSend(request, callContext(a2aVersion, false))));
            return null;
        } catch (A2AError error) {
            log.warn("A2A 1.0 请求被拒绝 id={} streaming={} code={} message={}",
                    id, streaming, error.getCode(), error.getMessage());
            if (streaming) {
                writeSseError(response, id, error);
                return null;
            }
            writeJson(response, errorToJson(id, error));
            return null;
        } catch (RuntimeException exception) {
            log.error("A2A 1.0 处理异常 id={} streaming={}", id, streaming, exception);
            A2AError error = new InternalError("服务内部错误");
            if (streaming) {
                writeSseError(response, id, error);
                return null;
            }
            writeJson(response, errorToJson(id, error));
            return null;
        }
    }

    private ResponseBodyEmitter stream(SendStreamingMessageRequest request, ServerCallContext callContext,
            HttpServletResponse response) {
        setSseHeaders(response);
        Flow.Publisher<SendStreamingMessageResponse> publisher = handler.onMessageSendStream(request, callContext);
        ResponseBodyEmitter emitter = new ResponseBodyEmitter(0L);
        AtomicLong eventId = new AtomicLong();
        AtomicBoolean finished = new AtomicBoolean();
        AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();
        Runnable cancel = () -> {
            if (finished.compareAndSet(false, true)) {
                Flow.Subscription current = subscription.get();
                if (current != null) {
                    current.cancel();
                }
                callContext.invokeEventConsumerCancelCallback();
            }
        };
        emitter.onTimeout(cancel);
        emitter.onError(throwable -> cancel.run());
        emitter.onCompletion(cancel);
        publisher.subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription current) {
                subscription.set(current);
                if (finished.get()) {
                    current.cancel();
                    return;
                }
                current.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(SendStreamingMessageResponse item) {
                if (finished.get()) {
                    return;
                }
                try {
                    emitter.send(SseFormatter.formatResponseAsSSE(item, eventId.getAndIncrement()), SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException exception) {
                    log.warn("A2A 1.0 流式事件发送失败，取消订阅 id={} eventId={}", request.getId(), eventId.get(),
                            exception);
                    cancel.run();
                }
            }

            @Override
            public void onError(Throwable throwable) {
                if (!finished.compareAndSet(false, true)) {
                    return;
                }
                log.error("A2A 1.0 流式事件源异常 id={}", request.getId(), throwable);
                try {
                    SendStreamingMessageResponse failure = new SendStreamingMessageResponse(
                            request.getId(), new InternalError("服务内部错误"));
                    emitter.send(SseFormatter.formatResponseAsSSE(failure, eventId.get()), SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException sendError) {
                    log.debug("A2A 1.0 流式错误事件未能送达 id={}", request.getId(), sendError);
                }
                emitter.complete();
            }

            @Override
            public void onComplete() {
                if (finished.compareAndSet(false, true)) {
                    emitter.complete();
                }
            }
        });
        return emitter;
    }

    private static void writeSseError(HttpServletResponse response, Object id, A2AError error) throws IOException {
        setSseHeaders(response);
        response.getWriter().write(
                SseFormatter.formatResponseAsSSE(new SendStreamingMessageResponse(id, error), 0L));
    }

    private static void setSseHeaders(HttpServletResponse response) {
        response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
    }

    private static void writeJson(HttpServletResponse response, String json) throws IOException {
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(json);
    }
}
