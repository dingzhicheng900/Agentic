package com.dzc.webagent.a2ui;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 两次工具调用的画面报文构造：把工具参数转成一条 A2UI 1.0 的 createSurface 消息。
 * A2uiRunEvents（事件流里插快照）与两个工具（给模型的返回里再次校验）共用这里的构造，
 * 保证「展示给前端的画面」与「校验给模型看的结论」来自同一份数据。
 * surfaceId 由后端从 toolCallId 派生（sha256 前 48 个 hex 字符），不让模型编，同会话不撞号；
 * 派生是确定性的，事件流与工具两边无需通信即得到同一个 id。
 */
public final class A2uiSurfaces {

    /** 一次工具调用对应的画面：operations 就是快照 content.a2ui_operations，也是落库内容 */
    public record Rendered(String toolCallId, String toolName, String surfaceId, List<Object> operations) {

        /** createSurface 里的 components 邻接表（校验与测试用） */
        @SuppressWarnings("unchecked")
        public List<Map<String, Object>> components() {
            Map<String, Object> message = (Map<String, Object>) operations.getFirst();
            Map<String, Object> createSurface = (Map<String, Object>) message.get("createSurface");
            return (List<Map<String, Object>>) createSurface.get("components");
        }
    }

    /** ask_user 的动作名：按钮点击后按它回传 */
    public static final String ASK_USER_ACTION = "ask_user_submit";

    private A2uiSurfaces() {
    }

    /**
     * ask_user（固定版式）：Card > Column：问题 Text + 选项按钮（或输入框 + 提交按钮）。
     * options 为空数组或缺省时走输入模式：TextField 的 value 绑定 dataModel /answer，
     * 提交按钮的动作 context 经 {"@path": "/answer"} 带上用户输入。
     * 组件 id 必须是 UAX #31 标识符（字母/下划线开头，不能带连字符），渲染器运行时强校验。
     */
    public static Rendered askUser(String toolCallId, String question, List<String> options) {
        List<Map<String, Object>> components = new ArrayList<>();
        List<Map<String, Object>> body = new ArrayList<>();
        body.add(node("q", "Text", Map.of("text", question)));

        if (options == null || options.isEmpty()) {
            body.add(node("input", "TextField", Map.of(
                    "label", "请输入你的回答",
                    "value", Map.of("@path", "/answer"))));
            body.add(node("submit", "Button", Map.of(
                    "child", "submitLabel",
                    "action", eventAction(ASK_USER_ACTION, Map.of("answer", Map.of("@path", "/answer"))))));
            body.add(node("submitLabel", "Text", Map.of("text", "提交")));
            body.add(node("answerRow", "Column", Map.of("children", List.of("input", "submit"))));
            body.add(node("body", "Column", Map.of("children", List.of("q", "answerRow"))));
        } else {
            List<String> optionButtons = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                String option = options.get(i);
                String buttonId = "option" + i;
                optionButtons.add(buttonId);
                body.add(node(buttonId, "Button", Map.of(
                        "child", buttonId + "Label",
                        "action", eventAction(ASK_USER_ACTION, Map.of("answer", option)))));
                body.add(node(buttonId + "Label", "Text", Map.of("text", option)));
            }
            body.add(node("options", "Column", Map.of("children", optionButtons)));
            body.add(node("body", "Column", Map.of("children", List.of("q", "options"))));
        }
        components.add(node("root", "Card", Map.of("child", "body")));
        components.addAll(body);
        return new Rendered(toolCallId, "ask_user", surfaceIdFor(toolCallId),
                List.of(createSurface(toolCallId, components, Map.of("answer", ""))));
    }

    /**
     * render_a2ui（模型自绘）：components 邻接表与可选 dataModel 原样进 createSurface，
     * surfaceId 仍由后端生成。参数结构是否合法交给校验器，构造不做结构判断。
     */
    public static Rendered renderA2ui(String toolCallId, JsonNode components, JsonNode dataModel) {
        Map<String, Object> createSurface = new LinkedHashMap<>();
        createSurface.put("surfaceId", surfaceIdFor(toolCallId));
        createSurface.put("catalogId", A2uiCatalog.BASIC_CATALOG_ID);
        // SSE 用 AgentScope 的 Jackson 2，落库用 Jackson 3。前者会把 Jackson 3 的 JsonNode
        // 编成含 nodeType 等属性的对象，先转成两边都能原样编码的 List / Map。
        JsonMapper mapper = JsonMapper.shared();
        createSurface.put("components", mapper.convertValue(components, List.class));
        if (dataModel != null && dataModel.isObject()) {
            createSurface.put("dataModel", mapper.convertValue(dataModel, Map.class));
        }
        return new Rendered(toolCallId, "render_a2ui", (String) createSurface.get("surfaceId"),
                List.of(Map.of("version", "1.0", "createSurface", createSurface)));
    }

    /** toolCallId → surfaceId：sha256 前 48 个 hex 字符（192 位），确定性派生 */
    public static String surfaceIdFor(String toolCallId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(("a2ui:" + toolCallId).getBytes(StandardCharsets.UTF_8));
            return "a2ui-" + HexFormat.of().formatHex(hash).substring(0, 48);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 缺少 SHA-256", e);
        }
    }

    /**
     * 生成失败兜底卡（固定版式）：Card > Column：标题 Text + 失败原因 Text。
     * A2UI 工具调用没产出合法画面时由 A2uiRunEvents 下发，保证每个画面位置都有可见结果、
     * 历史按轮次留痕可追溯。与正式画面走同一构造与校验器；模板本身过不了校验属于代码 bug。
     */
    public static Rendered failure(String toolCallId, String toolName, String reason) {
        List<Map<String, Object>> components = new ArrayList<>();
        components.add(node("root", "Card", Map.of("child", "body")));
        components.add(node("body", "Column", Map.of("children", List.of("title", "reason"))));
        components.add(node("title", "Text", Map.of("text", "界面生成失败")));
        components.add(node("reason", "Text", Map.of("text", reason)));
        return new Rendered(toolCallId, toolName, surfaceIdFor(toolCallId),
                List.of(createSurface(toolCallId, components, null)));
    }

    /** createSurface 里的 catalogId（快照 content 元数据用，来源与正式画面同一条） */
    @SuppressWarnings("unchecked")
    public static String catalogIdOf(Rendered rendered) {
        Map<String, Object> message = (Map<String, Object>) rendered.operations().getFirst();
        Map<String, Object> createSurface = (Map<String, Object>) message.get("createSurface");
        return (String) createSurface.get("catalogId");
    }

    /**
     * createSurface 消息（信封校验的对象，也是快照 a2ui_operations 的唯一元素）；version 在消息顶层，
     * 不在 createSurface 里。dataModel 为 null 时不带（失败卡没有绑定值，无需初始数据）。
     */
    private static Map<String, Object> createSurface(String toolCallId, List<Map<String, Object>> components,
                                                     Map<String, Object> dataModel) {
        Map<String, Object> createSurface = new LinkedHashMap<>();
        createSurface.put("surfaceId", surfaceIdFor(toolCallId));
        createSurface.put("catalogId", A2uiCatalog.BASIC_CATALOG_ID);
        createSurface.put("components", components);
        if (dataModel != null) {
            createSurface.put("dataModel", dataModel);
        }
        return Map.of("version", "1.0", "createSurface", createSurface);
    }

    /** 组件节点：id + component + 属性 */
    private static Map<String, Object> node(String id, String component, Map<String, Object> props) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("component", component);
        node.putAll(props);
        return node;
    }

    /** 动作：event 名 + context（值是字面量或 {"@path": ...} 绑定） */
    private static Map<String, Object> eventAction(String name, Map<String, Object> context) {
        return Map.of("event", Map.of("name", name, "context", context));
    }
}
