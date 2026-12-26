package com.dzc.mastercontrol.a2a;

import java.util.List;
import java.util.Optional;

/** 远端智能体目录：总控只通过它查找 Nacos 已发现的卡片。 */
public interface RemoteAgentCatalog {

    Optional<DiscoveredAgent> find(String name);

    List<DiscoveredAgent> all();

    /** 供系统提示使用的可用智能体名单；没有可用智能体时返回空串。 */
    String rosterDescription();
}
