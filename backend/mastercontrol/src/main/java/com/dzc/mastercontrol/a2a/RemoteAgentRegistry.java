package com.dzc.mastercontrol.a2a;

import com.dzc.mastercontrol.config.MasterControlA2aProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** 按登记名查配置与协议客户端，负责远端委派的统一分发。 */
@Component
public class RemoteAgentRegistry {

    private final MasterControlA2aProperties properties;
    private final Map<String, RemoteAgentClient> clientsByProtocol;

    public RemoteAgentRegistry(MasterControlA2aProperties properties, List<RemoteAgentClient> clients) {
        this.properties = properties;
        this.clientsByProtocol = clients.stream()
                .collect(Collectors.toUnmodifiableMap(RemoteAgentClient::protocol, client -> client));
    }

    public String ask(String agent, String task, Consumer<RemoteChunk> progress) {
        MasterControlA2aProperties.AgentEndpoint endpoint = endpoint(agent);
        if (endpoint == null || endpoint.baseUrl() == null || endpoint.baseUrl().isBlank()) {
            throw new RemoteAgentException("未配置远端智能体 " + agent + " 的地址");
        }
        RemoteAgentClient client = clientsByProtocol.get(endpoint.protocol());
        if (client == null) {
            throw new RemoteAgentException("不支持的远端协议版本：" + endpoint.protocol());
        }
        return client.ask(endpoint.baseUrl().strip(), task, progress);
    }

    private MasterControlA2aProperties.AgentEndpoint endpoint(String agent) {
        if (properties == null || properties.agents() == null) {
            return null;
        }
        MasterControlA2aProperties.Agents agents = properties.agents();
        return switch (agent) {
            case "order" -> agents.order();
            case "express" -> agents.express();
            case "meeting-room" -> agents.meetingRoom();
            default -> throw new RemoteAgentException("不支持该智能体，请检查登记名。");
        };
    }
}
