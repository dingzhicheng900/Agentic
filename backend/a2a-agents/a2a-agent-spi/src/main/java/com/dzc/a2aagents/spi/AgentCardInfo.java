package com.dzc.a2aagents.spi;

import java.util.List;

/**
 * 与协议版本无关的 Agent 卡片业务信息，由各协议基座转换成对应版本的 AgentCard。
 */
public record AgentCardInfo(
        String name,
        String description,
        String version,
        String skillId,
        String skillName,
        String skillDescription,
        List<String> tags,
        List<String> examples) {

    public AgentCardInfo {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name 不能为空");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description 不能为空");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("version 不能为空");
        }
        if (skillId == null || skillId.isBlank()) {
            throw new IllegalArgumentException("skillId 不能为空");
        }
        tags = tags == null ? List.of() : List.copyOf(tags);
        examples = examples == null ? List.of() : List.copyOf(examples);
    }
}
