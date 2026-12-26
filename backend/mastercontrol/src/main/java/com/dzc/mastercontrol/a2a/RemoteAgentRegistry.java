package com.dzc.mastercontrol.a2a;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** 按 Nacos 发现卡片中的协议接口选择客户端，负责远端委派的统一分发。 */
@Slf4j
@Component
public class RemoteAgentRegistry {

    private final RemoteAgentCatalog catalog;
    private final Map<String, RemoteAgentClient> clientsByProtocol;

    public RemoteAgentRegistry(RemoteAgentCatalog catalog, List<RemoteAgentClient> clients) {
        this.catalog = catalog;
        this.clientsByProtocol = clients.stream()
                .collect(Collectors.toUnmodifiableMap(RemoteAgentClient::protocol, client -> client));
    }

    public String ask(String agent, String task, Consumer<RemoteChunk> progress) {
        DiscoveredAgent discovered = catalog.find(agent)
                .orElseThrow(() -> new RemoteAgentException("未在 Nacos 发现该智能体：" + agent));
        for (DiscoveredInterface candidate : discovered.interfaces()) {
            RemoteAgentClient client = clientsByProtocol.get(candidate.protocol());
            if (client != null) {
                return client.ask(candidate.baseUrl(), task, progress);
            }
        }
        String protocols = discovered.interfaces().stream()
                .map(DiscoveredInterface::protocol)
                .collect(Collectors.joining(", "));
        log.warn("远端智能体没有可用客户端 agent={} protocols={}", agent, protocols);
        throw new RemoteAgentException("不支持的远端协议版本：" + protocols);
    }

    public String rosterDescription() {
        return catalog.rosterDescription();
    }
}
