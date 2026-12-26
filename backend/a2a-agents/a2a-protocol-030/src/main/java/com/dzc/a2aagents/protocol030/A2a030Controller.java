package com.dzc.a2aagents.protocol030;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.compat03.json.JsonProcessingException_v0_3;
import org.a2aproject.sdk.compat03.json.JsonUtil_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentCard_v0_3;
import org.a2aproject.sdk.compat03.spec.JSONRPCErrorResponse_v0_3;
import org.a2aproject.sdk.compat03.spec.JSONRPCError_v0_3;
import org.a2aproject.sdk.compat03.spec.SendMessageRequest_v0_3;
import org.a2aproject.sdk.compat03.spec.SendMessageResponse_v0_3;
import org.a2aproject.sdk.compat03.spec.SendStreamingMessageRequest_v0_3;
import org.a2aproject.sdk.compat03.spec.SendStreamingMessageResponse_v0_3;
import org.a2aproject.sdk.compat03.transport.jsonrpc.handler.JSONRPCRequestDecoder_v0_3;
import org.a2aproject.sdk.compat03.transport.jsonrpc.handler.JSONRPCHandler_v0_3;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** A2A 0.3 JSONRPC 端点与 AgentCard 发现地址，仅在 a2a.protocol=0.3 时装配。 */
@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "a2a", name = "protocol", havingValue = "0.3")
public class A2a030Controller {

    private static final MediaType SSE_MEDIA_TYPE = new MediaType("text", "event-stream", StandardCharsets.UTF_8);

    private final JSONRPCHandler_v0_3 handler;
    private final AgentCard_v0_3 agentCard;

    @GetMapping(value = "/.well-known/agent-card.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public String agentCard() {
        return toJson(agentCard);
    }

    @PostMapping("/a2a")
    public ResponseBodyEmitter a2a(@RequestBody String body,
            @RequestHeader(value = "A2A-Version", required = false) String a2aVersion,
            HttpServletResponse response) throws IOException {
        JSONRPCRequestDecoder_v0_3.DecodeResult decoded = JSONRPCRequestDecoder_v0_3.decode(body);
        if (unsupportedVersion(a2aVersion)) {
            Object requestId = decoded instanceof JSONRPCRequestDecoder_v0_3.DecodedRequest request
                    ? request.requestId()
                    : null;
            String method = decoded instanceof JSONRPCRequestDecoder_v0_3.DecodedRequest request
                    ? request.methodName()
                    : decoded instanceof JSONRPCRequestDecoder_v0_3.DecodeFailure failure ? failure.methodName() : null;
            JSONRPCError_v0_3 versionError = new JSONRPCError_v0_3(-32009, "协议版本不支持: " + a2aVersion, null);
            log.warn("A2A 0.3 协议版本不支持 id={} method={} version={}", requestId, method, a2aVersion);
            writeVersionError(response, requestId, method, versionError);
            return null;
        }
        if (decoded instanceof JSONRPCRequestDecoder_v0_3.DecodeFailure failure) {
            log.warn("A2A 0.3 请求被拒绝 id={} method={} code={} message={}",
                    failure.requestId(), failure.methodName(), failure.error().getCode(), failure.error().getMessage());
            writeError(response, failure);
            return null;
        }
        JSONRPCRequestDecoder_v0_3.DecodedRequest request = (JSONRPCRequestDecoder_v0_3.DecodedRequest) decoded;
        if (SendStreamingMessageRequest_v0_3.METHOD.equals(request.methodName())) {
            SendStreamingMessageRequest_v0_3 streamingRequest = (SendStreamingMessageRequest_v0_3) request.request();
            return stream(streamingRequest, callContext(true), response);
        }
        if (SendMessageRequest_v0_3.METHOD.equals(request.methodName())) {
            SendMessageRequest_v0_3 messageRequest = (SendMessageRequest_v0_3) request.request();
            try {
                SendMessageResponse_v0_3 messageResponse = handler.onMessageSend(messageRequest, callContext(false));
                writeJson(response, toJson(messageResponse));
            } catch (RuntimeException exception) {
                log.error("A2A 0.3 处理异常 id={}", messageRequest.getId(), exception);
                writeJson(response, errorJson(messageRequest.getId(), new JSONRPCError_v0_3(-32603, "服务内部错误", null)));
            }
            return null;
        }
        log.warn("A2A 0.3 不支持的方法 method={}", request.methodName());
        writeError(response, new JSONRPCRequestDecoder_v0_3.DecodeFailure(request.requestId(), request.methodName(),
                new JSONRPCError_v0_3(-32601, "方法不支持: " + request.methodName(), null)));
        return null;
    }

    private ResponseBodyEmitter stream(SendStreamingMessageRequest_v0_3 request, ServerCallContext callContext,
            HttpServletResponse response) {
        setSseHeaders(response);
        Flow.Publisher<SendStreamingMessageResponse_v0_3> publisher = handler.onMessageSendStream(request, callContext);
        ResponseBodyEmitter emitter = new ResponseBodyEmitter(0L);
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
            public void onNext(SendStreamingMessageResponse_v0_3 item) {
                if (finished.get()) {
                    return;
                }
                try {
                    emitter.send("data: " + toJson(item) + "\n\n", SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException exception) {
                    log.warn("A2A 0.3 流式事件发送失败，取消订阅 id={}", request.getId(), exception);
                    cancel.run();
                }
            }

            @Override
            public void onError(Throwable throwable) {
                if (!finished.compareAndSet(false, true)) {
                    return;
                }
                log.error("A2A 0.3 流式事件源异常 id={}", request.getId(), throwable);
                try {
                    SendStreamingMessageResponse_v0_3 failure = new SendStreamingMessageResponse_v0_3(
                            request.getId(), new JSONRPCError_v0_3(-32603, "服务内部错误", null));
                    emitter.send("data: " + toJson(failure) + "\n\n", SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException sendError) {
                    log.debug("A2A 0.3 流式错误事件未能送达 id={}", request.getId(), sendError);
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

    /** 客户端显式携带 A2A-Version 时只接受 0.3.x；缺省保持 0.3 客户端兼容。 */
    private static boolean unsupportedVersion(String version) {
        if (version == null || version.isBlank()) {
            return false;
        }
        return !"0.3".equals(version) && !"0.3.0".equals(version);
    }

    private void writeVersionError(HttpServletResponse response, Object requestId, String method,
            JSONRPCError_v0_3 error) throws IOException {
        String json = errorJson(requestId, error);
        if (SendStreamingMessageRequest_v0_3.METHOD.equals(method)) {
            setSseHeaders(response);
            response.getWriter().write("data: " + json + "\n\n");
            return;
        }
        writeJson(response, json);
    }

    private void writeError(HttpServletResponse response,
            JSONRPCRequestDecoder_v0_3.DecodeFailure failure) throws IOException {
        String json = errorJson(failure.requestId(), failure.error());
        if (SendStreamingMessageRequest_v0_3.METHOD.equals(failure.methodName())) {
            setSseHeaders(response);
            response.getWriter().write("data: " + json + "\n\n");
            return;
        }
        writeJson(response, json);
    }

    private static String errorJson(Object id, JSONRPCError_v0_3 error) {
        return toJson(new JSONRPCErrorResponse_v0_3(id, error));
    }

    private static ServerCallContext callContext(boolean streaming) {
        return new ServerCallContext(UnauthenticatedUser.INSTANCE,
                Map.of(A2a030Executor.STREAMING_STATE_KEY, streaming), Set.of(), "0.3.0");
    }

    private static String toJson(Object value) {
        try {
            return JsonUtil_v0_3.toJson(value);
        } catch (JsonProcessingException_v0_3 exception) {
            throw new IllegalStateException("A2A 0.3 响应序列化失败", exception);
        }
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
