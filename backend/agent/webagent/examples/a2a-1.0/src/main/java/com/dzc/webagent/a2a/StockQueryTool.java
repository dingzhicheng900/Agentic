package com.dzc.webagent.a2a;

import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.spec.A2AClientException;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.MessageSendConfiguration;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TextPart;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/** 单轮查询公开库存。地址由服务端固定，远端约定只返回一段十进制数量。 */
public final class StockQueryTool extends ToolBase {
    public static final String NAME = "query_stock";
    private static final String SKU = "[A-Z0-9-]{1,32}";
    private final JSONRPCTransport transport;

    /** 调用方持有并关闭 HTTP 客户端。示例只接入一个无需租户标识的接口。 */
    public StockQueryTool(AgentInterface endpoint, HttpClient http) {
        super(ToolBase.builder().name(NAME).description("按商品编码查询公开可用库存，不能下单。")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of("sku", Map.of("type", "string", "pattern", "^" + SKU + "$")),
                        "required", List.of("sku"), "additionalProperties", false))
                .readOnly(true).concurrencySafe(true));
        if (!"JSONRPC".equals(endpoint.protocolBinding()) || !endpoint.protocolVersion().matches("1\\.0(\\.\\d+)?")
                || endpoint.tenant() != null || http.followRedirects() != HttpClient.Redirect.NEVER) {
            throw new IllegalArgumentException("需要固定的 A2A 1.0 JSONRPC 单租户接口，且禁止重定向");
        }
        transport = new JSONRPCTransport(new JdkA2AHttpClient(http), null, endpoint, List.of());
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> input, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("只读查询公开库存"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        var context = param.getRuntimeContext();
        if (context == null || context.getUserId() == null || context.getUserId().isBlank()
                || context.getSessionId() == null || context.getSessionId().isBlank()) {
            return Mono.just(ToolResultBlock.error("缺少登录用户或会话"));
        }
        var input = param.getInput();
        if (input.size() != 1 || !(input.get("sku") instanceof String sku) || !sku.matches(SKU)) {
            return Mono.just(ToolResultBlock.error("只接受一个有效的商品编码 sku"));
        }
        // SDK 的 sendMessage 是阻塞调用。超时只结束本地等待，不代表远端任务已取消。
        return Mono.fromCallable(() -> query(sku))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(5))
                .onErrorReturn(TimeoutException.class, ToolResultBlock.error("库存查询超时"))
                .onErrorReturn(A2AClientException.class, ToolResultBlock.error("库存服务调用失败"));
    }

    private ToolResultBlock query(String sku) throws A2AClientException {
        var message = Message.builder().role(Message.Role.ROLE_USER)
                .parts(new TextPart("查询 " + sku + " 的可用库存，只返回非负整数。")).build();
        var params = MessageSendParams.builder().message(message)
                .configuration(MessageSendConfiguration.builder()
                        .acceptedOutputModes(List.of("text/plain")).returnImmediately(false).build())
                .build();
        EventKind result = transport.sendMessage(params, null);
        List<Part<?>> parts;
        if (result instanceof Message reply && reply.role() == Message.Role.ROLE_AGENT) {
            parts = reply.parts();
        } else if (result instanceof Task task && task.status().state() == TaskState.TASK_STATE_COMPLETED
                && task.artifacts() != null && task.artifacts().size() == 1) {
            parts = task.artifacts().getFirst().parts();
        } else {
            return ToolResultBlock.error("没有拿到已完成的库存结果");
        }
        if (parts.size() != 1 || !(parts.getFirst() instanceof TextPart count)
                || !count.text().matches("[0-9]{1,8}")) {
            return ToolResultBlock.error("库存数量格式错误");
        }
        return ToolResultBlock.text(sku + " 可用库存 " + count.text() + " 件");
    }
}
