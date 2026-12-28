package com.dzc.webagent.a2ui;

import com.networknt.schema.regex.JoniRegularExpressionFactory;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.path.NodePath;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 用官方 JSON Schema 校验一条完整的 agent → renderer 消息（A2UI 1.0）。
 * 校验分两层：
 * 1. 信封 + 组件结构：agent_to_renderer.json 一把校验。它的组件定义经 anyComponent 引用 catalog.json、
 *    其余类型引用 common_types.json，两个相对 $ref 通过 URI 前缀映射到 classpath:a2ui/ 解析——
 *    后端校验用的 schema 与前端渲染器的是同一份文件。
 * 2. 组合规则（schema 表达不了的）：每个组件名是目录已登记的；child / children / content
 *    等子节点引用的 id 在同一画面里存在；存在 id 为 root 的入口组件。
 * 返回给模型的中文错误列表要指明位置、组件和原因，空列表表示通过。
 */
public class A2uiValidator {

    private final A2uiCatalog catalog;
    private final Schema messageSchema;

    public A2uiValidator(A2uiCatalog catalog) {
        this.catalog = catalog;
        SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                // 官方 schema 的 Extensions 定义用 UAX #31 标识符正则（\p{XID_Start}），JDK 正则不认，换 joni
                .regularExpressionFactory(JoniRegularExpressionFactory.getInstance())
                .build();
        SchemaRegistry registry = SchemaRegistry.builder()
                .schemaRegistryConfig(config)
                // schema 文件里的相对 $ref 按官方 $id 前缀映射回 classpath。两条前缀：
                // agent_to_renderer 引 common_types.json / catalog.json（v1_0/ 下）；
                // catalog.json 自带子目录 $id（catalogs/basic/），它引的 common_types.json 也落回同一份文件
                .schemaIdResolvers(resolvers -> resolvers
                        .mapPrefix("https://a2ui.org/specification/v1_0/catalogs/basic/", "classpath:a2ui/")
                        .mapPrefix("https://a2ui.org/specification/v1_0/", "classpath:a2ui/"))
                .build();
        this.messageSchema = registry.getSchema(SchemaLocation.of("classpath:a2ui/agent_to_renderer.json"));
    }

    /** 校验一条 agent → renderer 消息；返回中文错误列表，空列表表示通过 */
    public List<String> validate(JsonNode message) {
        List<String> errors = new ArrayList<>();
        // 组件名预检：schema 的 anyComponent oneOf 对未知组件报一大串，这里先给可读的错
        List<JsonNode> components = componentsOf(message);
        for (int i = 0; i < components.size(); i++) {
            String name = componentName(components.get(i));
            if (!catalog.componentNames().contains(name)) {
                errors.add("components[%d]：未知组件 %s".formatted(i, quote(name)));
            }
        }
        for (Error error : messageSchema.validate(message)) {
            errors.add(humanize(error, components));
        }
        // 组合规则：入口组件、子节点引用、组件 id 合法性
        if (errors.isEmpty() && !hasRoot(components)) {
            errors.add("components：缺少 id 为 \"root\" 的入口组件");
        }
        for (String missing : missingChildRefs(components)) {
            errors.add(missing);
        }
        for (String invalid : invalidIds(components)) {
            errors.add(invalid);
        }
        return errors;
    }

    /** 信封校验错误 → 位置（组件名）+ 原因的中文描述 */
    private static String humanize(Error error, List<JsonNode> components) {
        String message = error.getMessage();
        String keyword = error.getKeyword();
        NodePath instance = error.getInstanceLocation();
        String at = describeLocation(instance, components);
        // 逐例映射常见关键词，其余保留库的原文（足够精确）
        String property = error.getProperty();
        return switch (keyword == null ? "" : keyword) {
            case "required" -> at + "缺少必填属性 " + quote(property == null ? message : property);
            case "additionalProperties", "unevaluatedProperties" ->
                    at + "未定义的属性 " + quote(property == null ? message : property);
            default -> at + message;
        };
    }

    /** 实例路径 → "components[2]（Text）：" 前缀；取不到组件名时只给路径 */
    private static String describeLocation(NodePath instance, List<JsonNode> components) {
        if (instance == null || instance.getNameCount() == 0) {
            return "消息：";
        }
        String path = instance.toString();
        String suffix = "：";
        // 在 components 数组里的错误带上组件名，如 components[2]（Text）：
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile(".*components/(\\d+)").matcher(path);
        if (matcher.matches()) {
            int index = Integer.parseInt(matcher.group(1));
            String name = index < components.size() ? componentName(components.get(index)) : null;
            String shown = name == null ? "" : "（" + name + "）";
            return "components[" + index + "]" + shown + suffix;
        }
        return path + suffix;
    }

    /** createSurface.components（当前只校验 createSurface 一类消息） */
    private static List<JsonNode> componentsOf(JsonNode message) {
        JsonNode components = message.path("createSurface").path("components");
        List<JsonNode> list = new ArrayList<>();
        if (components.isArray()) {
            components.forEach(list::add);
        }
        return list;
    }

    private static String componentName(JsonNode component) {
        JsonNode name = component == null ? null : component.get("component");
        return name == null || !name.isString() ? "?" : name.asString();
    }

    private static boolean hasRoot(List<JsonNode> components) {
        return components.stream().anyMatch(c ->
                c != null && c.has("id") && "root".equals(c.get("id").asString()));
    }

    /**
     * 子节点引用存在性。覆盖 catalog 里全部 Child / ChildList 引用：child（Card/Button）、
     * content 与 trigger（Modal）、children（Row/Column/List，数组或模板对象两种形式）、
     * tabs[].child（Tabs）。schema 只查结构不查引用目标，引用不存在的 id 会在前端渲染时才炸。
     */
    private static List<String> missingChildRefs(List<JsonNode> components) {
        Set<String> ids = new LinkedHashSet<>();
        for (JsonNode c : components) {
            JsonNode id = c.get("id");
            if (id != null && id.isString()) {
                ids.add(id.asString());
            }
        }
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < components.size(); i++) {
            JsonNode c = components.get(i);
            String name = componentName(c);
            checkRef(errors, i, name, "child", stringField(c, "child"), ids);
            checkRef(errors, i, name, "content", stringField(c, "content"), ids);
            checkRef(errors, i, name, "trigger", stringField(c, "trigger"), ids);
            JsonNode children = c.get("children");
            if (children != null && children.isArray()) {
                for (JsonNode child : children) {
                    checkRef(errors, i, name, "children", child.isString() ? child.asString() : null, ids);
                }
            } else if (children != null && children.isObject()) {
                // ChildList 模板形式：children 本身是对象，componentId 指向的模板组件同样要存在于本画面
                checkRef(errors, i, name, "children.componentId", stringField(children, "componentId"), ids);
            }
            JsonNode tabs = c.get("tabs");
            if (tabs != null && tabs.isArray()) {
                for (JsonNode tab : tabs) {
                    checkRef(errors, i, name, "tabs[].child", stringField(tab, "child"), ids);
                }
            }
        }
        return errors;
    }

    private static String stringField(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isString() ? value.asString() : null;
    }

    /**
     * 组件 id 必须是 UAX #31 标识符（XID_Start 开头，XID_Continue 续，官方 Extension 键同款规则）。
     * 官方 JSON schema 只声明了 string，渲染器在运行时强校验并把这类报文整个拒绝——
     * 必须在出后端前拦下，否则模型以为画面已显示（连字符命名如 option-0 是模型的常见写法）。
     * JDK 正则不支持 XID 属性、Character 也没有对应 API，用 joni 编译同一条模式——
     * 与渲染端的实现（V8 的 Unicode 属性正则）语义一致，也是 A2uiValidator 里 joni 依赖的唯一用途。
     */
    private static final org.joni.Regex UAX31_ID = new org.joni.Regex(
            "^[\\p{XID_Start}_][\\p{XID_Continue}_]*$", org.jcodings.specific.UTF8Encoding.INSTANCE);

    private static boolean isUax31Identifier(String id) {
        byte[] bytes = id.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.joni.Matcher matcher = UAX31_ID.matcher(bytes);
        return matcher.match(0, bytes.length, org.joni.Option.DEFAULT) >= 0;
    }

    private static List<String> invalidIds(List<JsonNode> components) {
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < components.size(); i++) {
            JsonNode id = components.get(i).get("id");
            if (id == null || !id.isString() || isUax31Identifier(id.asString())) {
                continue;
            }
            errors.add("components[%d]（%s）：组件 id %s 不是合法标识符"
                    .formatted(i, componentName(components.get(i)), quote(id.asString()))
                    + "（字母或下划线开头，只能含字母、数字、下划线，不能带连字符）");
        }
        return errors;
    }

    /** 引用不存在：错误里带上字段名（child / content / trigger / children.componentId 等）方便定位 */
    private static void checkRef(List<String> errors, int index, String name, String field, String ref, Set<String> ids) {
        if (ref != null && !ids.contains(ref)) {
            errors.add("components[%d]（%s）：%s 引用的组件 %s 不存在".formatted(index, name, field, quote(ref)));
        }
    }

    private static String quote(String value) {
        return value == null ? "?" : "\"" + value + "\"";
    }
}
