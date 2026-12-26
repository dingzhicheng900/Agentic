package com.dzc.a2aagents.protocol025;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.a2a.server.requesthandlers.JSONRPCHandler;
import io.a2a.spec.AgentCard;
import io.a2a.spec.InternalError;
import io.a2a.spec.InvalidParamsError;
import io.a2a.spec.InvalidRequestError;
import io.a2a.spec.JSONParseError;
import io.a2a.spec.JSONRPCError;
import io.a2a.spec.MessageSendParams;
import io.a2a.spec.MethodNotFoundError;
import io.a2a.spec.SendMessageRequest;
import io.a2a.spec.SendMessageResponse;
import io.a2a.spec.SendStreamingMessageRequest;
import io.a2a.spec.SendStreamingMessageResponse;
import io.a2a.util.Utils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** A2A 0.2.5 JSONRPC 端点与 AgentCard 发现地址，仅在 a2a.protocol=0.2.5 时装配。 */
@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "a2a", name = "protocol", havingValue = "0.2.5")
public class A2a025Controller {

    private static final MediaType SSE_MEDIA_TYPE = new MediaType("text", "event-stream", StandardCharsets.UTF_8);
    private static final ObjectMapper MAPPER = Utils.OBJECT_MAPPER;
    private static final String SEND_MESSAGE_METHOD = "message/send";
    private static final String SEND_STREAMING_MESSAGE_METHOD = "message/stream";

    private final JSONRPCHandler handler;
    private final AgentCard agentCard;

    @GetMapping(value = "/.well-known/agent.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public String agentCard() throws JsonProcessingException {
        return MAPPER.writeValueAsString(agentCard);
    }

    @PostMapping("/a2a")
    public ResponseBodyEmitter a2a(@RequestBody String body,
            @RequestHeader(value = "A2A-Version", required = false) String a2aVersion,
            HttpServletResponse response) throws IOException {
        Object id = null;
        boolean streaming = false;
        try {
            JsonNode root = parseEnvelope(body);
            id = extractId(root);
            String method = envelopeMethod(root);
            streaming = SEND_STREAMING_MESSAGE_METHOD.equals(method);
            requireSupportedVersion(a2aVersion);
            MessageSendParams params = parseParams(root.get("params"), streaming);
            if (streaming) {
                SendStreamingMessageRequest request = new SendStreamingMessageRequest(id, params);
                return stream(request, response);
            }
            SendMessageRequest request = new SendMessageRequest(id, params);
            SendMessageResponse messageResponse = handler.onMessageSend(request);
            writeJson(response, MAPPER.writeValueAsString(messageResponse));
            return null;
        } catch (JSONRPCError error) {
            log.warn("A2A 0.2.5 请求被拒绝 id={} streaming={} code={} message={}",
                    id, streaming, error.getCode(), error.getMessage());
            if (streaming) {
                writeSseError(response, id, error);
                return null;
            }
            writeJson(response, errorToJson(id, error));
            return null;
        } catch (RuntimeException exception) {
            log.error("A2A 0.2.5 处理异常 id={} streaming={}", id, streaming, exception);
            JSONRPCError error = new InternalError("服务内部错误");
            if (streaming) {
                writeSseError(response, id, error);
                return null;
            }
            writeJson(response, errorToJson(id, error));
            return null;
        }
    }

    private ResponseBodyEmitter stream(SendStreamingMessageRequest request, HttpServletResponse response) {
        setSseHeaders(response);
        Flow.Publisher<SendStreamingMessageResponse> publisher = handler.onMessageSendStream(request);
        ResponseBodyEmitter emitter = new ResponseBodyEmitter(0L);
        AtomicBoolean finished = new AtomicBoolean();
        AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();
        Runnable cancel = () -> {
            if (finished.compareAndSet(false, true)) {
                Flow.Subscription current = subscription.get();
                if (current != null) {
                    current.cancel();
                }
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
                    emitter.send("data: " + MAPPER.writeValueAsString(item) + "\n\n", SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException exception) {
                    log.warn("A2A 0.2.5 流式事件发送失败，取消订阅 id={}", request.getId(), exception);
                    cancel.run();
                }
            }

            @Override
            public void onError(Throwable throwable) {
                if (!finished.compareAndSet(false, true)) {
                    return;
                }
                log.error("A2A 0.2.5 流式事件源异常 id={}", request.getId(), throwable);
                try {
                    emitter.send("data: " + errorToJson(request.getId(), new InternalError("服务内部错误")) + "\n\n",
                            SSE_MEDIA_TYPE);
                } catch (IOException | RuntimeException sendError) {
                    log.debug("A2A 0.2.5 流式错误事件未能送达 id={}", request.getId(), sendError);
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

    /** 客户端显式携带 A2A-Version 时只接受 0.2.x；缺省保持 0.2.5 客户端兼容。 */
    private static void requireSupportedVersion(String version) throws JSONRPCError {
        if (version == null || version.isBlank()) {
            return;
        }
        if ("0.2.5".equals(version) || "0.2".equals(version)) {
            return;
        }
        throw new JSONRPCError(-32009, "协议版本不支持: " + version, null);
    }

    private static JsonNode parseEnvelope(String body) throws JSONRPCError {
        if (body == null || body.isBlank()) {
            throw new JSONParseError("请求报文为空");
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (JsonProcessingException exception) {
            throw new JSONParseError("请求报文解析失败");
        }
        if (root == null || !root.isObject()) {
            throw new InvalidRequestError("请求报文必须是 JSON 对象");
        }
        return root;
    }

    private static Object extractId(JsonNode root) throws JSONRPCError {
        JsonNode id = root.get("id");
        if (id == null || id.isNull()) {
            return null;
        }
        if (id.isTextual()) {
            return id.asText();
        }
        if (id.isIntegralNumber()) {
            return id.asLong();
        }
        throw new InvalidRequestError("JSON-RPC id 必须是字符串、数字或 null");
    }

    private static String envelopeMethod(JsonNode root) throws JSONRPCError {
        JsonNode jsonrpc = root.get("jsonrpc");
        if (jsonrpc == null || !jsonrpc.isTextual() || !"2.0".equals(jsonrpc.asText())) {
            throw new InvalidRequestError("jsonrpc 版本必须是 2.0");
        }
        JsonNode method = root.get("method");
        if (method == null || !method.isTextual()) {
            throw new InvalidRequestError("缺少 method 字段");
        }
        String name = method.asText();
        if (!SEND_MESSAGE_METHOD.equals(name) && !SEND_STREAMING_MESSAGE_METHOD.equals(name)) {
            throw new MethodNotFoundError(null, "方法不支持: " + name, null);
        }
        return name;
    }

    /** 解析 params 并写入流式标记，执行器据此区分阻塞与流式调用。 */
    private static MessageSendParams parseParams(JsonNode paramsNode, boolean streaming) throws JSONRPCError {
        if (paramsNode == null || !paramsNode.isObject()) {
            throw new InvalidParamsError("params 解析失败");
        }
        MessageSendParams params;
        try {
            params = MAPPER.treeToValue(paramsNode, MessageSendParams.class);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new InvalidParamsError("params 解析失败");
        }
        if (params == null || params.message() == null) {
            throw new InvalidParamsError("params.message 不能为空");
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (params.metadata() != null) {
            metadata.putAll(params.metadata());
        }
        metadata.put(A2a025Executor.STREAMING_STATE_KEY, streaming);
        return new MessageSendParams(params.message(), params.configuration(), metadata);
    }

    private static String errorToJson(Object id, JSONRPCError error) {
        ObjectNode envelope = MAPPER.createObjectNode();
        envelope.put("jsonrpc", "2.0");
        if (id == null) {
            envelope.putNull("id");
        } else {
            envelope.set("id", MAPPER.valueToTree(id));
        }
        envelope.set("error", MAPPER.valueToTree(error));
        try {
            return MAPPER.writeValueAsString(envelope);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A2A 0.2.5 错误响应序列化失败", exception);
        }
    }

    private static void writeSseError(HttpServletResponse response, Object id, JSONRPCError error) throws IOException {
        setSseHeaders(response);
        response.getWriter().write("data: " + errorToJson(id, error) + "\n\n");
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
