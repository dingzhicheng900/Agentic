package com.dzc.mastercontrol.a2a;

/** 远端委派失败：消息是受控中文提示，不把底层异常细节暴露给主模型。 */
public class RemoteAgentException extends RuntimeException {

    public RemoteAgentException(String message) {
        super(message);
    }

    public RemoteAgentException(String message, Throwable cause) {
        super(message, cause);
    }
}
