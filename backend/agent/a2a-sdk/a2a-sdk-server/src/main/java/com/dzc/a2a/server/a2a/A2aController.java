package com.dzc.a2a.server.a2a;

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
import org.a2aproject.sdk.spec.InternalError;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.callContext;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.envelopeMethod;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.errorToJson;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.extractId;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.parseEnvelope;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.toJson;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.toSendMessage;
import static com.dzc.a2a.server.a2a.A2aJsonRpcSupport.toSendStreamingMessage;

/**
 * A2A 1.0 JSONRPC 端点与 AgentCard 发现地址：按 /agents/{agentId}/ 前缀路由到各自 Agent 的处理器。
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class A2aController {

    private static final MediaType SSE_MEDIA_TYPE = new MediaType("text", "event-stream", StandardCharsets.UTF_8);

    private final A2aAgentRegistry registry;

    /** 协议发现：卡片声明 1.0 与 JSONRPC 绑定，接口地址取自配置。 */
    @GetMapping(value = "/agents/{agentId}/.well-known/agent-card.json",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public String agentCard(@PathVariable("agentId") String agentId) {
        return toJson(runtime(agentId).card());
    }

    /**
     * 收发原生 JSON-RPC，不套业务信封；按 method 分发：SendMessage 同步返回 JSON，
     * SendStreamingMessage 返回 SSE 事件流。解析与信封校验失败抛 SDK 类型化错误，统一在这里映射。
     */
    @PostMapping("/agents/{agentId}/a2a")
    public ResponseBodyEmitter a2a(@PathVariable("agentId") String agentId,
            @RequestBody String body,
            @RequestHeader(value = "A2A-Version", required = false) String a2aVersion,
            HttpServletResponse response) throws IOException {
        A2aAgentRegistry.AgentRuntime runtime = runtime(agentId);
        Object id = null;
        boolean streaming = false;
        try {
            JsonObject envelope = parseEnvelope(body);
            id = extractId(envelope);
            String method = envelopeMethod(envelope);
            streaming = A2AMethods.SEND_STREAMING_MESSAGE_METHOD.equals(method);
            if (streaming) {
                SendStreamingMessageRequest request = toSendStreamingMessage(envelope);
                return stream(request, runtime.handler(), callContext(a2aVersion, true), response);
            }
            SendMessageRequest request = toSendMessage(envelope);
            writeJson(response,
                    toJson(runtime.handler().onMessageSend(request, callContext(a2aVersion, false))));
            return null;
        } catch (A2AError error) {
            log.warn("A2A 请求被拒绝 id={} streaming={} code={} message={}",
                    id, streaming, error.getCode(), error.getMessage());
            if (streaming) {
                writeSseError(response, id, error);
                return null;
            }
            writeJson(response, errorToJson(id, error));
            return null;
        } catch (RuntimeException exception) {
            log.error("A2A 处理异常 id={} streaming={}", id, streaming, exception);
            A2AError error = new InternalError("服务内部错误");
            if (streaming) {
                writeSseError(response, id, error);
                return null;
            }
            writeJson(response, errorToJson(id, error));
            return null;
        }
    }

    /** 按路由解析目标 Agent；未知 Agent 一律 404。 */
    private A2aAgentRegistry.AgentRuntime runtime(String agentId) {
        return registry.resolve(agentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "A2A Agent 不存在：" + agentId));
    }

    /** 订阅 SDK 流式事件并逐帧写成 SSE；客户端断开时取消订阅并通知 SDK 停止事件消费。 */
    private ResponseBodyEmitter stream(SendStreamingMessageRequest request, JSONRPCHandler handler,
            ServerCallContext callContext, HttpServletResponse response) {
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
                    log.warn("A2A 流式事件发送失败，取消订阅 id={} eventId={}", request.getId(), eventId.get(),
                            exception);
                    cancel.run();
                }
            }

            @Override
            public void onError(Throwable throwable) {
                if (!finished.compareAndSet(false, true)) {
                    return;
                }
                log.error("A2A 流式事件源异常 id={}", request.getId(), throwable);
                try {
                    SendStreamingMessageResponse failure = new SendStreamingMessageResponse(
                            request.getId(), new InternalError("服务内部错误"));
                    emitter.send(SseFormatter.formatResponseAsSSE(failure, eventId.get()), SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException sendError) {
                    log.debug("A2A 流式错误事件未能送达 id={}", request.getId(), sendError);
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

    /** 流式请求在开流前就被协议校验拒绝：按 SSE 发一条 JSON-RPC 错误事件。 */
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

    /** 阻塞路径直接写 UTF-8 JSON，与原先 produces=application/json 的响应体保持一致。 */
    private static void writeJson(HttpServletResponse response, String json) throws IOException {
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(json);
    }
}
