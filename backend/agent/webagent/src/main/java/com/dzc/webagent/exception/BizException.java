package com.dzc.webagent.exception;

import lombok.Getter;

/** 业务异常：message 直接给前端展示；错误码决定 HTTP 状态码与失败响应体的 code。 */
@Getter
public class BizException extends RuntimeException {

    private final ErrorCode code;

    public BizException(ErrorCode code) {
        super(code.getMessage());
        this.code = code;
    }

    /** 用默认文案之外的自定义文案（如 UNAUTHORIZED + 「用户不存在」） */
    public BizException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }
}
