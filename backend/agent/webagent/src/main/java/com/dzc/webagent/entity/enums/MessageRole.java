package com.dzc.webagent.entity.enums;

import com.mybatisflex.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 消息角色：数据库存储值与接口字段值均为小写英文 */
@Getter
@AllArgsConstructor
public enum MessageRole {

    USER("user"),
    ASSISTANT("assistant");

    /**
     * -- GETTER --
     * 供持久层与接口映射使用的小写值
     */
    @EnumValue
    @JsonValue
    private final String value;
}
