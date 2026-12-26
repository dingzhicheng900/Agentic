package com.dzc.a2aagents.protocol100;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2AMessage;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2ARequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageRequest;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.A2AMethods;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.a2aproject.sdk.spec.InvalidRequestError;
import org.a2aproject.sdk.spec.JSONParseError;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.MethodNotFoundError;

import java.util.Map;
import java.util.Set;

/** A2A 1.0 JSON-RPC 报文辅助：解析、信封校验、序列化与调用上下文。 */
final class A2a100JsonRpcSupport {

    /** ServerCallContext.state 的键：Controller 标记本次请求为流式，执行器据此选择 LLM 调用方式。 */
    static final String STREAMING_STATE_KEY = "a2aagents.streaming";

    private A2a100JsonRpcSupport() {
    }

    static JsonObject parseEnvelope(String body) {
        if (body == null || body.isBlank()) {
            throw new JSONParseError("请求报文为空");
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(body);
        } catch (RuntimeException exception) {
            throw new JSONParseError("请求报文解析失败");
        }
        if (!root.isJsonObject()) {
            throw new InvalidRequestError("请求报文必须是 JSON 对象");
        }
        return root.getAsJsonObject();
    }

    static Object extractId(JsonObject envelope) {
        JsonElement id = envelope.get("id");
        if (id == null || id.isJsonNull()) {
            return null;
        }
        if (!id.isJsonPrimitive()) {
            throw new InvalidRequestError("JSON-RPC id 必须是字符串、数字或 null");
        }
        JsonPrimitive primitive = id.getAsJsonPrimitive();
        if (primitive.isString()) {
            return primitive.getAsString();
        }
        if (primitive.isNumber()) {
            return primitive.getAsNumber();
        }
        throw new InvalidRequestError("JSON-RPC id 必须是字符串、数字或 null");
    }

    static String envelopeMethod(JsonObject envelope) {
        JsonElement jsonrpc = envelope.get("jsonrpc");
        if (jsonrpc == null || !jsonrpc.isJsonPrimitive()
                || !jsonrpc.getAsJsonPrimitive().isString()
                || !A2AMessage.JSONRPC_VERSION.equals(jsonrpc.getAsString())) {
            throw new InvalidRequestError("jsonrpc 版本必须是 2.0");
        }
        JsonElement methodElement = envelope.get("method");
        if (methodElement == null || !methodElement.isJsonPrimitive()
                || !methodElement.getAsJsonPrimitive().isString()) {
            throw new InvalidRequestError("缺少 method 字段");
        }
        String method = methodElement.getAsString();
        if (!A2AMethods.SEND_MESSAGE_METHOD.equals(method)
                && !A2AMethods.SEND_STREAMING_MESSAGE_METHOD.equals(method)) {
            throw new MethodNotFoundError(null, "方法不支持: " + method, null);
        }
        return method;
    }

    static SendMessageRequest toSendMessage(JsonObject envelope) {
        return parseRequest(envelope, SendMessageRequest.class);
    }

    static SendStreamingMessageRequest toSendStreamingMessage(JsonObject envelope) {
        return parseRequest(envelope, SendStreamingMessageRequest.class);
    }

    private static <T extends A2ARequest<MessageSendParams>> T parseRequest(JsonObject envelope, Class<T> type) {
        T request;
        try {
            request = JsonUtil.OBJECT_MAPPER.fromJson(envelope, type);
        } catch (RuntimeException exception) {
            throw new InvalidParamsError("params 解析失败");
        }
        if (request.getParams() == null || request.getParams().message() == null) {
            throw new InvalidParamsError("params.message 不能为空");
        }
        return request;
    }

    /** 错误响应固定带 id（JSON-RPC 2.0 要求，id 不可知时为 null），且不带 result。 */
    static String errorToJson(Object id, A2AError error) {
        JsonObject envelope = new JsonObject();
        envelope.addProperty("jsonrpc", A2AMessage.JSONRPC_VERSION);
        envelope.add("id", id == null ? JsonNull.INSTANCE : JsonUtil.OBJECT_MAPPER.toJsonTree(id));
        envelope.add("error", JsonUtil.OBJECT_MAPPER.toJsonTree(error));
        return envelope.toString();
    }

    static String toJson(Object value) {
        try {
            return JsonUtil.toJson(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A2A 响应序列化失败", exception);
        }
    }

    static ServerCallContext callContext(String requestedProtocolVersion, boolean streaming) {
        return new ServerCallContext(UnauthenticatedUser.INSTANCE,
                Map.of(STREAMING_STATE_KEY, streaming), Set.of(), requestedProtocolVersion);
    }
}
