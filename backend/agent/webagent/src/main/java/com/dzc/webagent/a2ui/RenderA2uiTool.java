package com.dzc.webagent.a2ui;

import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/**
 * render_a2ui（模型自绘，里程碑 2）：模型按官方基础目录自由组合组件生成画面。
 * surfaceId 由后端生成，工具描述在启动时从 catalog.json 生成（固定引言 + 目录 instructions
 * 原文 + 组件签名清单），不手写第二份。
 */
public class RenderA2uiTool extends ToolBase {

    private final A2uiValidator validator;

    public RenderA2uiTool(A2uiCatalog catalog, A2uiValidator validator) {
        super(ToolBase.builder()
                .name("render_a2ui")
                .description(catalog.renderToolDescription())
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "components", Map.of(
                                        "type", "array",
                                        "items", Map.of("type", "object"),
                                        "description", "A2UI 组件邻接表：数组，每个元素带唯一 id、component 名与该组件的属性，"
                                                + "组件间用 child / children 的 id 引用连接；必须包含 id 为 \"root\" 的入口组件"),
                                "dataModel", Map.of(
                                        "type", "object",
                                        "description", "可选的画面初始数据模型，供 {\"@path\": ...} 绑定取值")),
                        "required", List.of("components")))
                .readOnly(true)
                .concurrencySafe(true));
        this.validator = validator;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("生成画面是展示操作，直接放行。"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        String toolCallId = param.getToolUseBlock().getId();
        List<String> errors = validate(toolCallId, param.getInput());
        String text = errors.isEmpty()
                ? "画面已显示给用户。用户在画面上的操作会以新消息形式回到对话。"
                : "画面没有显示给用户，报文未通过校验，请按错误修正 components 后重新调用本工具。错误："
                        + String.join("；", errors);
        return Mono.just(ToolResultBlock.builder()
                .id(toolCallId)
                .name(getName())
                .output(List.of(TextBlock.builder().text(text).build()))
                .build());
    }

    /** 参数构造 + 官方 schema 校验；返回给模型看的中文错误列表 */
    private List<String> validate(String toolCallId, Map<String, Object> input) {
        JsonNode components = JsonMapper.builder().build().valueToTree(input.get("components"));
        if (!components.isArray()) {
            return List.of("components：缺少必填的数组参数");
        }
        JsonNode dataModel = JsonMapper.builder().build().valueToTree(input.get("dataModel"));
        return validator.validate(JsonMapper.builder().build().valueToTree(
                A2uiSurfaces.renderA2ui(toolCallId, components,
                        dataModel != null && dataModel.isObject() ? dataModel : null)
                        .operations().getFirst()));
    }
}
