package com.dzc.webagent.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.dzc.webagent.exception.ErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应信封：成功与失败共用一个形状，由 web/ApiResultAdvice 自动包装，Controller 不认识它。
 * 成功：code=OK、message=ok、data=业务数据；无返回体接口 data=null。
 * 失败：code=错误码（ErrorCode 枚举名）、message=可直接展示的中文文案、data=null、traceId 供排障。
 */
@Schema(description = "统一响应信封",
        example = """
                {"code":"OK","message":"ok","data":{}}
                {"code":"SESSION_NOT_FOUND","message":"会话不存在","data":null,"traceId":"7f3a9c1e…"}""")
public record ApiResult<T>(

        @Schema(description = "成功为 OK；失败为错误码（如 SESSION_NOT_FOUND）", example = "OK")
        String code,

        @Schema(description = "成功为 ok；失败为可直接展示的中文文案", example = "ok")
        String message,

        @Schema(description = "业务数据；失败或接口无返回体时为 null")
        T data,

        @Schema(description = "失败时的链路追踪 id，与响应头 X-Trace-Id 一致，用于日志检索；成功时不出现")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String traceId) {

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>("OK", "ok", data, null);
    }

    public static ApiResult<Void> ok() {
        return ok(null);
    }

    public static ApiResult<Void> fail(ErrorCode code, String message, String traceId) {
        return new ApiResult<>(code.name(), message, null, traceId);
    }
}
