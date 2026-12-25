package com.dzc.webagent.chat;

import com.dzc.webagent.auth.CurrentUser;
import com.dzc.webagent.config.OpenApiConfig;
import com.dzc.webagent.observability.OtelTracingFilter;
import com.dzc.webagent.observability.RequestTraceContext;
import io.agentscope.core.agui.runtime.AguiRequestBodyParser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

/**
 * AG-UI 1.0 流式对话端点（HTTP + SSE 传输）：POST 一个 RunAgentInput，返回 AG-UI 事件流。
 * 返回 Flux 由 Spring MVC 桥接为 text/event-stream；前端用 fetch ReadableStream 读取（EventSource 不支持 POST）。
 * 请求体不交给 MVC 的 Jackson 3 反序列化：AG-UI 模型是 Jackson 2 注解，统一走官方 AguiRequestBodyParser。
 */
@Tag(name = "AG-UI 流式对话", description = """
        基于 [AG-UI 1.0 协议](https://docs.ag-ui.com)（HTTP + SSE 传输）：发消息拿 SSE 流、中途停止。
        用户身份取自登录态（Sa-Token），不由请求体传入。

        请求体是 AG-UI 标准的 `RunAgentInput`：`threadId` 填**会话 uuid**（先调「新建会话」拿到），
        `runId` 由客户端生成、每次运行唯一，`messages` 是消息数组（本轮发言即 `{"id","role":"user","content"}`）。
        对话上下文由服务端记忆：`messages` 只需带本轮新增消息，带全量历史也只取最后一轮之后的部分。
        `threadId` 不是本人会话时返回 404；`messages` 与 `resume` 都为空返回 400；同会话上一条流未结束时返回 409。

        SSE 每帧的 `data` 是一个 AG-UI 事件 JSON，`type` 是大写事件名，均由 AgentScope 官方适配器映射：
        `RUN_STARTED` → `REASONING_MESSAGE_START/CONTENT/END`（思考过程）→ `TEXT_MESSAGE_START/CONTENT/END`
        → `TOOL_CALL_START/ARGS/END` → `TOOL_CALL_RESULT` → `RUN_FINISHED`；
        出错时以 `RUN_ERROR`（带 `message`、`code`）收尾，与 `RUN_FINISHED` 互斥；未映射的 AgentScope 事件透传为 `RAW`。""")
@SecurityRequirement(name = OpenApiConfig.TOKEN_SCHEME)
@RestController
@RequiredArgsConstructor
public class ChatController {

    // 对话服务：运行 agent、转发事件流并落库
    private final ChatService chatService;
    // AG-UI 官方解析器：原始 JSON → RunAgentInput
    private final AguiRequestBodyParser bodyParser = new AguiRequestBodyParser();

    @Operation(summary = "运行 agent 并以 SSE 接收 AG-UI 事件流")
    @PostMapping(value = "/api/agui", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> run(@RequestBody String body, HttpServletRequest request) {
        RequestTraceContext trace = (RequestTraceContext) request.getAttribute(
                OtelTracingFilter.REQUEST_TRACE_ATTRIBUTE);
        return chatService.run(CurrentUser.id(), bodyParser.parse(body),
                trace == null ? RequestTraceContext.disabled() : trace);
    }

    @Operation(summary = "中断当前回复")
    @PostMapping("/api/sessions/{id}/stop")
    public void stop(@PathVariable String id) {
        chatService.stop(CurrentUser.id(), id);
    }
}
