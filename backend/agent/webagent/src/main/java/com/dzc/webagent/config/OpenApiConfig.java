package com.dzc.webagent.config;

import com.dzc.webagent.model.ApiResult;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OpenAPI 文档元信息、鉴权方案与统一响应契约补丁；Swagger UI 在 /docs（OpenAPI JSON 在 /v3/api-docs）。
 * 文档路径不在 /api/** 下，不受 Sa-Token 拦截器影响，未登录也能打开 /docs。
 *
 * 契约补丁（unifiedResponseCustomizer）：Controller 不认识 ApiResult、响应包装由 ApiResultAdvice 在运行时做，
 * springdoc 只能看到裸对象 / void，所以文档这边用 OpenApiCustomizer 把响应包回信封——
 * 2xx 的 JSON 响应换成 allOf[ApiResult, {data: 原响应}]，void 接口补 data 为可空对象的信封，
 * 每个接口补一条 default 失败响应；/api/agui（text/event-stream）与 springdoc 自身路径不动。
 * 新增接口不需要为此加任何注解。ApiResult 组件由 ModelConverters 从 record 的 @Schema 生成，不手抄字段。
 */
@Configuration
public class OpenApiConfig {

    /** Sa-Token 的 token 名，同时是请求头名（application.yml: sa-token.token-name，改这里要同步） */
    public static final String TOKEN_HEADER = "webagent-token";

    /** Swagger UI「Authorize」按钮里的方案 id，控制器用 @SecurityRequirement(name = ...) 引用 */
    public static final String TOKEN_SCHEME = "webagentToken";

    private static final String API_RESULT_REF = "#/components/schemas/ApiResult";

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                        .title("webagent API")
                        .description("""
                                网页版通用 agent：用户管理、会话管理、流式输出。

                                统一响应契约：`/api/**` 的 JSON 响应都是信封 `{code, message, data}`——
                                成功 code=OK、message=ok、data=业务数据（登出/改名/删除/中断这类无返回体接口 data=null）；
                                失败 data=null、code 为错误码（如 SESSION_NOT_FOUND）、message 可直接展示、
                                traceId 与响应头 X-Trace-Id 一致（排障时拿它 grep 日志）。HTTP 状态码语义不变。
                                POST /api/agui 的 SSE 帧体是 AG-UI 事件 JSON，/api/actuator/** 不包装。

                                鉴权：Sa-Token JWT（Simple 模式），请求头或 Cookie 名都是 `webagent-token`。
                                调试带鉴权的接口：先调 /api/auth/login 或 /api/auth/register（注册即登录），
                                在响应的 **Response headers → Set-Cookie** 里复制 `webagent-token=` 后面那段值
                                （浏览器同源的话也可从 DevTools 的 Cookie 里取），
                                点右上角 Authorize 粘贴，之后每个请求都会自动带上 `webagent-token: <值>`。
                                token 原文即可，不要加 `Bearer ` 前缀；服务端重启后 JWT 会话失效，需重新登录取 token。

                                注意：POST /api/agui 返回 text/event-stream（SSE，AG-UI 事件流），
                                Swagger UI 只会在流结束后一次性显示全部帧，实时调试仍建议用前端页面或 curl -N。
                                """)
                        .version("v1"))
                .components(new Components().addSecuritySchemes(TOKEN_SCHEME,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name(TOKEN_HEADER)
                                .description("""
                                        登录态 token 原文（Sa-Token 的 JWT，见 /api/auth/login 响应的 Set-Cookie）。
                                        服务端 sa-token.is-read-header=true，故按请求头 `webagent-token` 校验。""")));
    }

    /** 统一响应契约补丁：作用于 /api/** 下全部接口（springdoc 自动收集 OpenApiCustomizer bean） */
    @Bean
    public OpenApiCustomizer unifiedResponseCustomizer() {
        return openApi -> {
            registerApiResultSchema(openApi);
            Paths paths = openApi.getPaths();
            if (paths == null) {
                return;
            }
            paths.forEach((path, pathItem) -> {
                if (!path.startsWith("/api/")) {
                    return; // /v3/api-docs、/swagger-ui/**、/docs 不以 /api/ 开头，天然排除
                }
                pathItem.readOperationsMap().values().forEach(operation -> patchOperation(operation.getResponses()));
            });
        };
    }

    /** ApiResult 组件 schema：从 record 的 @Schema 注解生成（ModelConverters），连带的引用 schema 一并注册 */
    private static void registerApiResultSchema(OpenAPI openApi) {
        ResolvedSchema resolved = ModelConverters.getInstance().readAllAsResolvedSchema(ApiResult.class);
        Components components = openApi.getComponents() != null ? openApi.getComponents() : new Components();
        if (resolved != null && resolved.referencedSchemas != null) {
            resolved.referencedSchemas.forEach(components::addSchemas);
        }
        openApi.setComponents(components);
    }

    /** 2xx 响应包进信封；其余接口补一条 default 失败响应 */
    private static void patchOperation(ApiResponses responses) {
        responses.forEach((code, response) -> {
            if (code.length() == 3 && code.charAt(0) == '2') {
                patchSuccess(response);
            }
        });
        if (responses.get("default") == null) {
            responses.put("default", failureResponse());
        }
    }

    private static void patchSuccess(ApiResponse response) {
        Content content = response.getContent();
        if (content == null) {
            // void 接口：没有响应体描述，补一个 data 为可空对象的信封
            response.setContent(new Content().addMediaType("*/*", new MediaType().schema(envelope(null))));
            return;
        }
        content.forEach((name, mediaType) -> {
            if (isJsonMediaType(name)) {
                // 原响应 schema 原样塞进 data（可能是 $ref，也可能是内联 array/object），不解析内部表示
                mediaType.setSchema(envelope(mediaType.getSchema()));
            }
            // text/event-stream（/api/agui）不动
        });
    }

    /** 信封：allOf[ApiResult $ref, {data: 原响应 schema}]；dataSchema 为 null 时 data 是可空对象 */
    private static Schema<?> envelope(Schema<?> dataSchema) {
        Schema<?> wrapper = new Schema<>().addProperties("data",
                dataSchema != null ? dataSchema : new Schema<>().nullable(true));
        return new Schema<>()
                .addAllOfItem(new Schema<>().$ref(API_RESULT_REF))
                .addAllOfItem(wrapper);
    }

    private static ApiResponse failureResponse() {
        Map<String, Object> example = new LinkedHashMap<>();
        example.put("code", "SESSION_NOT_FOUND");
        example.put("message", "会话不存在");
        example.put("data", null);
        example.put("traceId", "7f3a9c1e0b2d4c5a8e9f0a1b2c3d4e5f");
        return new ApiResponse()
                .description("失败（HTTP 状态码照旧）：code 为错误码（ErrorCode 枚举名），message 可直接展示，"
                        + "data 为 null，traceId 与响应头 X-Trace-Id 一致，供日志排障")
                .content(new Content().addMediaType("*/*",
                        new MediaType().schema(new Schema<>().$ref(API_RESULT_REF)).example(example)));
    }

    /** JSON 媒体类型（springdoc 实际输出可能是通配媒体类型或 application/json） */
    private static boolean isJsonMediaType(String mediaTypeName) {
        return "*/*".equals(mediaTypeName)
                || "application/*".equals(mediaTypeName)
                || mediaTypeName.startsWith("application/json");
    }
}
