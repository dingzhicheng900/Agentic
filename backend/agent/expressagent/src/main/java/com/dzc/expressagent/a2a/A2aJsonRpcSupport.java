package com.dzc.expressagent.a2a;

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
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.a2aproject.sdk.spec.InvalidRequestError;
import org.a2aproject.sdk.spec.JSONParseError;
import org.a2aproject.sdk.spec.MethodNotFoundError;

import java.util.Map;
import java.util.Set;

/** A2A JSON-RPC 端点的报文辅助：解析、信封校验、序列化与调用上下文。 */
final class A2aJsonRpcSupport {

    /** ServerCallContext.state 的键：Controller 标记本次请求为流式，执行器据此选择 LLM 调用方式。 */
    static final String STREAMING_STATE_KEY = "expressagent.streaming";

    private A2aJsonRpcSupport() {
    }

    /** 语法错误按 -32700；合法 JSON 但顶层不是对象（含批量数组）按 -32600，A2A 不使用批量请求。 */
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

    /** 先于其他字段提取，保证后续校验失败时错误响应仍能回显合法 id；非法类型按 -32600 且 id 为 null。 */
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

    /** 校验 JSON-RPC 信封与 method；只接受阻塞与流式两种发消息方法，其余按 -32601 拒绝。 */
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

    /** 校验 params 并按目标请求类型转换，复用已解析的 JSON 树，避免对报文解析两遍。 */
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
            // 类型不匹配抛 JsonSyntaxException；SDK record 构造校验失败抛普通 RuntimeException，都归 params 非法
            throw new InvalidParamsError("params 解析失败");
        }
        if (request.getParams() == null || request.getParams().message() == null) {
            throw new InvalidParamsError("params.message 不能为空");
        }
        return request;
    }

    /**
     * 错误响应固定带 id（JSON-RPC 2.0 要求，id 不可知时为 null）。
     * SDK 的 A2AErrorResponse 走默认 Gson，会省略值为 null 的 id 字段，这里显式补齐且不带 result。
     */
    static String errorToJson(Object id, A2AError error) {
        JsonObject envelope = new JsonObject();
        envelope.addProperty("jsonrpc", A2AMessage.JSONRPC_VERSION);
        envelope.add("id", id == null ? JsonNull.INSTANCE : JsonUtil.OBJECT_MAPPER.toJsonTree(id));
        envelope.add("error", JsonUtil.OBJECT_MAPPER.toJsonTree(error));
        return envelope.toString();
    }

    /** SDK 序列化按 checked 异常声明；本服务边界统一包成非受检异常。 */
    static String toJson(Object value) {
        try {
            return JsonUtil.toJson(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A2A 响应序列化失败", exception);
        }
    }

    /** 首版无认证：统一匿名用户；请求协议版本取自 A2A-Version 头，交给 SDK 校验；流式标记供执行器区分模式。 */
    static ServerCallContext callContext(String requestedProtocolVersion, boolean streaming) {
        return new ServerCallContext(UnauthenticatedUser.INSTANCE,
                Map.of(STREAMING_STATE_KEY, streaming), Set.of(), requestedProtocolVersion);
    }
}
