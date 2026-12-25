package com.dzc.webagent.entity.enums;

import com.mybatisflex.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 消息结束状态：用户消息为空，助手消息记录本轮完成、中断或出错状态 */
@Getter
@AllArgsConstructor
public enum MessageStatus {

    COMPLETED("completed"),
    STOPPED("stopped"),
    ERROR("error");

    /**
     * -- GETTER --
     * 供持久层与接口映射使用的小写值
     */
    @EnumValue
    @JsonValue
    private final String value;
}
