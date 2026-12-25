package com.dzc.webagent.a2ui;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A2UI 1.0 官方基础目录（resources/a2ui/catalog.json）的启动时加载与查询。
 * 三份官方文件逐字节复制自前端 @a2ui/web_core 0.17.0 包（见 resources/a2ui/_来源与说明.md），
 * 升级 @a2ui/web_core 后要重新复制，前端有逐字节一致性测试把着。
 */
public class A2uiCatalog {

    /** 基础目录 id：createSurface 的 catalogId 与它一致，渲染器才能解析到同一套组件 */
    public static final String BASIC_CATALOG_ID = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json";

    private static final String CLASSPATH = "a2ui/catalog.json";
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final String catalogId;
    private final String instructions;
    /** 组件名 → 目录里的组件定义（校验器做组件名预检、工具描述生成用） */
    private final Map<String, JsonNode> components;

    public A2uiCatalog() {
        JsonNode root = loadCatalog();

        this.catalogId = root.path("catalogId").asString();
        this.instructions = root.path("instructions").asString();
        Map<String, JsonNode> components = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : root.path("components").properties()) {
            components.put(entry.getKey(), entry.getValue());
        }
        this.components = Map.copyOf(components);
    }

    private static JsonNode loadCatalog() {
        URL resource = A2uiCatalog.class.getClassLoader().getResource(CLASSPATH);
        if (resource == null) {
            throw new IllegalStateException("缺少官方目录资源 " + CLASSPATH + "（应随 jar 打包）");
        }
        try (InputStream in = resource.openStream()) {
            return JSON_MAPPER.readTree(in);
        } catch (JacksonException e) {
            throw new IllegalStateException("官方目录资源 " + CLASSPATH + " 解析失败", e);
        } catch (IOException e) {
            throw new IllegalStateException("官方目录资源 " + CLASSPATH + " 读取失败", e);
        }
    }

    public String catalogId() {
        return catalogId;
    }

    /** 目录自带的组件使用说明原文（render_a2ui 工具描述的中段） */
    public String instructions() {
        return instructions;
    }

    public Set<String> componentNames() {
        return components.keySet();
    }

    public JsonNode component(String name) {
        return components.get(name);
    }

    /**
     * render_a2ui 工具描述内嵌的最小示例（单选题：ChoicePicker 点选 + 提交按钮把值回传）。
     * 单独放常量是给测试用：A2uiCatalogTest 拿同一份常量过官方校验器，保证「描述教给模型的写法」
     * 与「校验器认的写法」永不脱节——模型照示例写却校验失败是最伤信心的退化路径。
     */
    static final String EXAMPLE_COMPONENTS_JSON = """
            [
              {"id": "root", "component": "Card", "child": "body"},
              {"id": "body", "component": "Column", "children": ["question", "picker", "submit"]},
              {"id": "question", "component": "Text", "text": {"@path": "/quiz/question"}},
              {"id": "picker", "component": "ChoicePicker", "label": "你的答案",
               "options": [
                 {"label": "A", "value": "A"},
                 {"label": "B", "value": "B"},
                 {"label": "C", "value": "C"}
               ],
               "value": {"@path": "/quiz/selected"}},
              {"id": "submit", "component": "Button", "child": "submitLabel",
               "action": {"event": {"name": "submit_quiz", "context": {"answer": {"@path": "/quiz/selected"}}}}},
              {"id": "submitLabel", "component": "Text", "text": "提交"}
            ]
            """;

    /** 与 EXAMPLE_COMPONENTS_JSON 配套的初始 dataModel：selected 绑定的字符串数组必须是合法 JSON */
    static final String EXAMPLE_DATA_MODEL_JSON = """
            {"quiz": {"question": "下面哪句成语使用正确？", "selected": []}}
            """;

    /**
     * render_a2ui 的工具描述：固定引言 + 动作回传规则与最小示例 + 目录自带 instructions 原文
     * + 按 properties 生成的组件签名清单（枚举值直接列出）。
     * 描述在启动时从目录生成，不手写第二份——目录更新时签名自动跟上。
     */
    public String renderToolDescription() {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                生成一段可交互的界面（卡片、列表、表单等）展示给用户。适用场景：内容用纯文字说不清、
                需要结构化展示（表格、卡片、步骤），或希望用户在界面上直接操作（点选、填写）。
                简单的问答、闲聊、一句话能说清的内容仍然直接用文字回答，不要调用本工具。
                界面按 A2UI 1.0 规范描述：components 是组件邻接表（数组，每个元素带唯一 id 与 component 名），
                id 为 "root" 的组件是画面入口；组件间用 child / children 的 id 引用连接，不能内联嵌套；
                文本与属性值可用 {"@path": "/..."} 绑定到 dataModel。一次调用创建一个新画面，不支持更新已有画面。

                【动作回传】只有 Button 能让用户的操作回到对话：给 Button 配
                "action": {"event": {"name": "动作名", "context": {"键": 字面量或 {"@path": "/..."}}}}
                用户点击后动作会以一条新消息回到对话。ChoicePicker、TextField、CheckBox 等表单组件的 value
                只写进本画面的 dataModel，无论用户怎么点都不会回到对话——凡是希望用户「作答 / 提交」的画面，
                必须再放一个带 action 的 Button，用 {"@path": ...} 把 dataModel 里要回传的字段接进 context；
                纯展示的画面不需要按钮。最小示例（单选题：点选后点「提交」，选中的值回传）——
                components 参数：
                """.stripIndent());
        sb.append(EXAMPLE_COMPONENTS_JSON);
        sb.append("dataModel 参数：\n").append(EXAMPLE_DATA_MODEL_JSON);
        sb.append('\n').append(instructions).append('\n');
        sb.append("\n组件清单（必填属性在前，括号内是取值类型；枚举属性已列出全部可选值）：\n");
        for (Map.Entry<String, JsonNode> entry : components.entrySet()) {
            sb.append("- ").append(entry.getKey()).append(": ").append(signature(entry.getValue())).append('\n');
        }
        sb.append("\n组件定义以本清单为准，不必读取任何文件来找组件；写出清单之外的属性或未知组件会被校验器拒绝并退回重写。\n");
        return sb.toString();
    }

    /** 组件签名：必填属性标 (必填)，其余列可选；类型取 schema 的 type 或 $ref 尾段 */
    private static String signature(JsonNode definition) {
        Set<String> required = new LinkedHashSet<>();
        Map<String, String> props = new LinkedHashMap<>();
        collect(definition, required, props);
        List<String> parts = new ArrayList<>();
        for (String name : props.keySet()) {
            String type = props.get(name);
            String marker = required.contains(name) ? " 必填" : " 可选";
            parts.add(name + marker + (type.isEmpty() ? "" : "(" + type + ")"));
        }
        return String.join("、", parts);
    }

    /** 从组件定义（含 allOf 展开臂）里收集 properties 与 required */
    private static void collect(JsonNode schema, Set<String> required, Map<String, String> props) {
        if (schema == null || !schema.isObject()) {
            return;
        }
        if (schema.has("required")) {
            for (JsonNode name : schema.get("required")) {
                required.add(name.asString());
            }
        }
        JsonNode properties = schema.get("properties");
        if (properties != null && properties.isObject()) {
            for (Map.Entry<String, JsonNode> entry : properties.properties()) {
                props.putIfAbsent(entry.getKey(), propType(entry.getValue()));
            }
        }
        JsonNode allOf = schema.get("allOf");
        if (allOf != null) {
            for (JsonNode arm : allOf) {
                collect(arm, required, props);
            }
        }
    }

    /**
     * 属性的取值类型：枚举直接列出全部可选值，其次 type，再次 $ref 尾段。
     * 枚举要排在 type 前面——variant 这类枚举属性往往同时带 "type": "string"，
     * 模型看不见可选值就会按旧版 A2UI 文档猜（Text.variant 被猜成 h4 是踩过一次的真实坑）。
     */
    private static String propType(JsonNode node) {
        if (node.has("enum")) {
            List<String> values = new ArrayList<>();
            node.get("enum").forEach(value -> values.add(value.asString()));
            return String.join("|", values);
        }
        if (node.has("type")) {
            return node.get("type").asString();
        }
        if (node.has("$ref")) {
            return refName(node.get("$ref").asString());
        }
        return "";
    }

    /** common_types.json#/$defs/Child → Child */
    private static String refName(String ref) {
        int slash = ref.lastIndexOf('/');
        return slash >= 0 ? ref.substring(slash + 1) : ref;
    }
}
