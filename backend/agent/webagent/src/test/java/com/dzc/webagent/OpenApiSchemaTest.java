package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Iterator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /v3/api-docs 的统一响应契约测试：/api/** 的 2xx 响应在文档里是 ApiResult 信封（allOf + data），
 * void 接口补信封，每个接口有 default 失败响应；/api/agui 的 SSE 响应不被包装。
 * /v3/api-docs 不在 /api/** 下，免登录。
 */
class OpenApiSchemaTest extends BaseIntegrationTest {

    @Autowired MockMvc mvc;
    private final ObjectMapper om = new ObjectMapper();

    @Test
    void apiDocsCarryUnifiedEnvelope() throws Exception {
        MvcResult result = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode doc = om.readTree(result.getResponse().getContentAsString());

        // ApiResult 组件 schema 已注册
        assertThat(doc.path("components").path("schemas").has("ApiResult")).isTrue();

        // /api/sessions GET：2xx 是信封，data 是数组
        JsonNode listSchema = jsonSchema(doc.path("paths").path("/api/sessions").path("get")
                .path("responses").path("200"));
        assertThat(listSchema).isNotNull();
        assertThat(refToApiResult(listSchema)).isTrue();
        assertThat(listSchema.path("allOf").get(1).path("properties").path("data").path("type").asText())
                .isEqualTo("array");

        // void 接口（登出）：也有信封，data 是（可空）对象
        JsonNode logoutSchema = jsonSchema(doc.path("paths").path("/api/auth/logout").path("post")
                .path("responses").path("200"));
        assertThat(logoutSchema).isNotNull();
        assertThat(refToApiResult(logoutSchema)).isTrue();
        assertThat(logoutSchema.path("allOf").get(1).path("properties").path("data").isObject()).isTrue();

        // 每个接口有 default 失败响应（$ref ApiResult）
        JsonNode listDefault = jsonSchema(doc.path("paths").path("/api/sessions").path("get")
                .path("responses").path("default"));
        assertThat(listDefault).isNotNull();
        assertThat(refToApiResult(listDefault)).isTrue();
    }

    /** /api/agui：SSE 响应保持原样，没有 JSON 信封 */
    @Test
    void aguiStreamIsNotWrappedInDocs() throws Exception {
        MvcResult result = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode doc = om.readTree(result.getResponse().getContentAsString());

        JsonNode responses = doc.path("paths").path("/api/agui").path("post").path("responses");
        assertThat(responses.path("200").path("content").isObject()).isTrue();
        JsonNode content = responses.path("200").path("content");
        Iterator<String> keys = content.fieldNames();
        boolean hasSse = false;
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.startsWith("text/event-stream")) {
                hasSse = true;
                assertThat(content.get(key).has("schema")
                        && content.get(key).get("schema").has("allOf")).isFalse();
            }
        }
        assertThat(hasSse).as("/api/agui 的 200 响应应有 text/event-stream 媒体类型").isTrue();
    }

    /** 2xx 响应内容里的 JSON schema：优先通配媒体类型与 application/json，退而找 application/json 变体 */
    private static JsonNode jsonSchema(JsonNode response) {
        if (response.isMissingNode()) {
            return null;
        }
        JsonNode content = response.get("content");
        if (content == null || !content.isObject()) {
            return null;
        }
        for (String key : new String[] {"*/*", "application/json"}) {
            if (content.has(key)) {
                return content.get(key).get("schema");
            }
        }
        Iterator<String> keys = content.fieldNames();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.startsWith("application/json")) {
                return content.get(key).get("schema");
            }
        }
        return null;
    }

    /** schema 是否 $ref 到 ApiResult 组件：default 失败响应是裸 $ref，2xx 信封是 allOf 第一项 $ref */
    private static boolean refToApiResult(JsonNode schema) {
        JsonNode direct = schema.get("$ref");
        if (direct != null && direct.asText().endsWith("/components/schemas/ApiResult")) {
            return true;
        }
        JsonNode allOf = schema.get("allOf");
        if (allOf == null || allOf.isEmpty()) {
            return false;
        }
        JsonNode ref = allOf.get(0).get("$ref");
        return ref != null && ref.asText().endsWith("/components/schemas/ApiResult");
    }
}
