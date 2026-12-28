package com.dzc.webagent.a2ui;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A2uiValidator：官方 schema 加载 + 三类消息校验。
 * 这是设计文档第 12 节风险项的第一步——networknt 能否解析官方 schema 的相对 $ref 走不通就退回手写校验。
 */
class A2uiValidatorTest {

    private static A2uiValidator validator;
    private static JsonMapper mapper;

    @BeforeAll
    static void setUp() {
        validator = new A2uiValidator(new A2uiCatalog());
        mapper = JsonMapper.builder().build();
    }

    /** 合法的 ask_user 报文（与 A2uiSurfaces 构造的一致）通过 */
    @Test
    void validAskUserMessagePasses() {
        A2uiSurfaces.Rendered rendered = A2uiSurfaces.askUser("call_1", "这周想先学哪块？",
                List.of("Agent 基础", "前端", "部署"));
        List<String> errors = validator.validate(mapper.valueToTree(rendered.operations().getFirst()));
        assertThat(errors).isEmpty();
    }

    /** 输入模式（没有 options）也通过 */
    @Test
    void validAskUserInputModePasses() {
        A2uiSurfaces.Rendered rendered = A2uiSurfaces.askUser("call_2", "想怎么改进？", List.of());
        assertThat(validator.validate(mapper.valueToTree(rendered.operations().getFirst()))).isEmpty();
    }

    /** 未知组件名报错且指明位置 */
    @Test
    void unknownComponentFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[{"id":"root","component":"FooBar"}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("未知组件") && e.contains("FooBar"));
    }

    /** 未定义的属性（旧式英文拼写、旧式 path 绑定）报错 */
    @Test
    void unknownPropertyFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"Card","child":"body"},
                   {"id":"body","component":"Column","children":["t"]},
                   {"id":"t","component":"Text","text":"hi","colour":"red"}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("components[2]") && e.contains("colour"));
    }

    /** 旧式 {"path": ...} 绑定（1.0 用 @path）报错 */
    @Test
    void legacyPathBindingFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"Card","child":"body"},
                   {"id":"body","component":"Column","children":["t"]},
                   {"id":"t","component":"Text","text":{"path":"/answer"}}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).isNotEmpty();
    }

    /** 子节点引用不存在报错 */
    @Test
    void missingChildRefFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"Card","child":"ghost"}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("child") && e.contains("ghost") && e.contains("不存在"));
    }

    /** Modal.trigger 引用不存在的组件：schema 查得出缺属性查不出坏引用，校验器必须拦下 */
    @Test
    void missingModalTriggerRefFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"Modal","trigger":"ghostBtn","content":"panel"},
                   {"id":"panel","component":"Text","text":"内容"}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("trigger") && e.contains("ghostBtn") && e.contains("不存在"));
    }

    /** 动态列表 children 模板形式的 componentId 引用不存在：同样拦下 */
    @Test
    void missingChildListTemplateComponentIdFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"List","children":{"componentId":"ghostTpl","path":"/items"}}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("componentId") && e.contains("ghostTpl") && e.contains("不存在"));
    }

    /** 合法的 Modal（trigger/content 都存在）与模板列表（模板组件已定义）通过：对照用例 */
    @Test
    void validModalAndTemplateChildrenPass() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"Modal","trigger":"openBtn","content":"panel"},
                   {"id":"openBtn","component":"Button","child":"openLabel",
                    "action":{"event":{"name":"open_modal","context":{}}}},
                   {"id":"openLabel","component":"Text","text":"打开"},
                   {"id":"panel","component":"List","children":{"componentId":"itemTpl","path":"/items"}},
                   {"id":"itemTpl","component":"Text","text":{"@path":"/label"}}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        assertThat(validator.validate(message)).isEmpty();
    }

    /** 组件 id 带 kebab-case（非法 UAX #31 标识符）：schema 查不出、渲染器会拒绝，校验器必须拦下 */
    @Test
    void invalidComponentIdFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"root","component":"Card","child":"option-0"},
                   {"id":"option-0","component":"Text","text":"hi"}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("option-0") && e.contains("不是合法标识符"));
    }

    /** 缺 root 入口组件报错 */
    @Test
    void missingRootFails() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":[
                   {"id":"body","component":"Column","children":[]}]}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID));
        List<String> errors = validator.validate(message);
        assertThat(errors).anyMatch(e -> e.contains("root"));
    }

    /** surfaceId 从 toolCallId 确定性派生，48 个 hex 字符 */
    @Test
    void surfaceIdIsDeterministicAndLong() {
        String first = A2uiSurfaces.surfaceIdFor("call_1");
        assertThat(A2uiSurfaces.surfaceIdFor("call_1")).isEqualTo(first);
        assertThat(A2uiSurfaces.surfaceIdFor("call_2")).isNotEqualTo(first);
        assertThat(first).startsWith("a2ui-").hasSize(53);
    }
}
