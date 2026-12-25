package com.dzc.webagent.a2ui;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * render_a2ui 工具描述的内容把关。模型在这个工具上踩过两个真实坑，描述必须把它们挡住：
 * 1. 卡片没有提交按钮——表单组件只写本地 dataModel，只有带 action 的 Button 能把操作回传到对话；
 * 2. 属性取值按旧版 A2UI 文档猜——Text.variant 被猜成 h4（1.0 只有 caption|body）。
 * 另外：描述内嵌的最小示例必须能过官方校验器，且确实在描述里——教给模型的写法就是校验器认的写法。
 */
class A2uiCatalogTest {

    private static A2uiCatalog catalog;
    private static A2uiValidator validator;
    private static JsonMapper mapper;

    @BeforeAll
    static void setUp() {
        catalog = new A2uiCatalog();
        validator = new A2uiValidator(catalog);
        mapper = JsonMapper.builder().build();
    }

    /** 描述含动作回传规则与「免读文件」指引（模型曾为查组件定义连读五次磁盘） */
    @Test
    void descriptionExplainsActionFeedback() {
        String description = catalog.renderToolDescription();
        assertThat(description).contains("只有 Button");
        assertThat(description).contains("不会回到对话");
        assertThat(description).contains("不必读取任何文件");
    }

    /** 签名清单直接列出枚举可选值 */
    @Test
    void signatureListsEnumValues() {
        String description = catalog.renderToolDescription();
        assertThat(description).contains("caption|body");               // Text.variant
        assertThat(description).contains("default|primary|borderless"); // Button.variant
        assertThat(description).contains("checkbox|chips");             // ChoicePicker.displayStyle
    }

    /** 描述内嵌的最小示例能过官方校验器（示例与校验器脱节的话，模型照抄必失败） */
    @Test
    void embeddedExamplePassesValidator() {
        JsonNode message = mapper.readTree("""
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s",
                 "components":%s,"dataModel":%s}}
                """.formatted(A2uiCatalog.BASIC_CATALOG_ID,
                A2uiCatalog.EXAMPLE_COMPONENTS_JSON, A2uiCatalog.EXAMPLE_DATA_MODEL_JSON));
        List<String> errors = validator.validate(message);
        assertThat(errors).isEmpty();
    }

    /** 示例常量确实内嵌在描述里（防止改描述时把示例删了，校验却还在测常量） */
    @Test
    void descriptionEmbedsTheExample() {
        String description = catalog.renderToolDescription();
        assertThat(description).contains(A2uiCatalog.EXAMPLE_COMPONENTS_JSON.strip());
        assertThat(description).contains(A2uiCatalog.EXAMPLE_DATA_MODEL_JSON.strip());
    }
}
