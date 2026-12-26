package com.dzc.mastercontrol.a2a;

import java.util.List;
import java.util.stream.Collectors;

/** 从 Nacos 卡片映射出的远端智能体，名称、描述、技能与可用协议接口全部来自卡片。 */
public record DiscoveredAgent(
        String name,
        String description,
        String version,
        List<DiscoveredInterface> interfaces,
        List<DiscoveredSkill> skills) {

    public DiscoveredAgent {
        interfaces = List.copyOf(interfaces);
        skills = List.copyOf(skills);
    }

    /** 系统提示里的一行名单：名称、描述和技能说明。 */
    public String rosterLine() {
        StringBuilder line = new StringBuilder("- ").append(name).append("：").append(description);
        if (!skills.isEmpty()) {
            String skillText = skills.stream()
                    .map(skill -> skill.description() == null || skill.description().isBlank()
                            ? skill.name()
                            : skill.name() + "（" + skill.description() + "）")
                    .collect(Collectors.joining("；"));
            line.append(" 技能：").append(skillText);
        }
        return line.toString();
    }
}
