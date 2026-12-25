package com.dzc.webagent.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 错误码：枚举名即下发给前端的 code（前端 shared/api/types.ts 的 ErrorCode 是它的镜像，改这里要同步）。
 * 每个错误码自带 HTTP 状态码与默认中文文案（文案直接展示给用户，不改写）；
 * HTTP 状态码语义照旧保留（401 / 404 / 409 等），失败响应体的形状见 ApiResult。
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "未登录或登录已过期"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    INVALID_PARAMETER(HttpStatus.BAD_REQUEST, "请求参数不合法"),
    USERNAME_TAKEN(HttpStatus.BAD_REQUEST, "用户名已被占用"),
    EMPTY_MESSAGE(HttpStatus.BAD_REQUEST, "消息内容不能为空"),
    ACTION_TOO_LARGE(HttpStatus.BAD_REQUEST, "界面动作过大，已拒绝"),
    INVALID_RUN_INPUT(HttpStatus.BAD_REQUEST, "请求体不是合法的 AG-UI RunAgentInput"),
    SESSION_NOT_FOUND(HttpStatus.NOT_FOUND, "会话不存在"),
    ENDPOINT_NOT_FOUND(HttpStatus.NOT_FOUND, "接口不存在"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持"),
    SESSION_BUSY(HttpStatus.CONFLICT, "该会话正在生成回复，请等待完成或点击停止"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求内容类型不支持"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误");

    /** 该错误码对应的 HTTP 状态码（语义照旧） */
    private final HttpStatus status;

    /** 默认中文文案，可直接展示给用户 */
    private final String message;
}
