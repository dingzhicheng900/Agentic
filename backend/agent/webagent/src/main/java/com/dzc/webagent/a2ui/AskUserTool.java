package com.dzc.webagent.a2ui;

import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ask_user（固定版式，里程碑 1）：让 agent 在对话里摆出一张提问卡片——有限选项点选，或自由输入。
 * 画面本体由 A2uiRunEvents 在 TOOL_CALL_END 之后以 ACTIVITY_SNAPSHOT 下发；
 * 这个工具的返回只负责把「已显示」或校验错误告知模型。
 */
public class AskUserTool extends ToolBase {

    private final A2uiValidator validator;

    public AskUserTool(A2uiValidator validator) {
        super(ToolBase.builder()
                .name("ask_user")
                .description("""
                        向用户提问并展示一张可选可填的卡片。需要用户在有限选项里做决定（给出 options），
                        或需要一段结构化输入（不给 options，给输入框）时使用；一般对话仍直接用文字提问。
                        用户在卡片上提交后，答案会作为一条新消息回到对话里。""")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "question", Map.of(
                                        "type", "string",
                                        "description", "要问用户的问题，一句话说清"),
                                "options", Map.of(
                                        "type", "array",
                                        "items", Map.of("type", "string"),
                                        "description", "可选的选项列表（每项一个按钮）。缺省或空数组时改为输入框让用户自由作答")),
                        "required", List.of("question")))
                .readOnly(true)
                .concurrencySafe(true));
        this.validator = validator;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("向用户提问的卡片是展示操作，直接放行。"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        // 与 A2uiRunEvents 用同一构造 + 同一校验器：这里再校验一次，结论必然与快照一致
        String toolCallId = param.getToolUseBlock().getId();
        List<String> errors = validate(toolCallId, param.getInput());
        String text = errors.isEmpty()
                ? "提问卡片已显示给用户，等待用户在卡片上作答；答案会以新消息形式回到对话，本轮到此为止。"
                : "界面没有显示给用户，报文未通过校验，请修正后重新调用本工具。错误：" + String.join("；", errors);
        return Mono.just(ToolResultBlock.builder()
                .id(toolCallId)
                .name(getName())
                .output(List.of(TextBlock.builder().text(text).build()))
                .build());
    }

    /** 参数构造 + 官方 schema 校验；返回给模型看的中文错误列表 */
    private List<String> validate(String toolCallId, Map<String, Object> input) {
        String question = text(input.get("question"));
        if (question == null) {
            return List.of("question：缺少必填的字符串参数");
        }
        List<String> options = strings(input.get("options"));
        return validator.validate(JsonMapper.builder().build().valueToTree(
                A2uiSurfaces.askUser(toolCallId, question, options).operations().getFirst()));
    }

    private static String text(Object value) {
        return value instanceof String s && !s.isBlank() ? s : null;
    }

    /** options 逐项转字符串，混入非字符串时按 null 处理（工具参数 schema 已限制，这里只是兜底） */
    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s) {
                options.add(s);
            }
        }
        return options;
    }
}
