package com.dzc.mastercontrol.a2a;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.ai.AgentService;
import com.alibaba.nacos.api.ai.AiFactory;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.ai.model.a2a.AgentCardDetailInfo;
import com.alibaba.nacos.api.ai.model.agent.AgentSearchRequest;
import com.alibaba.nacos.api.ai.model.agent.AgentSummary;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.model.Page;
import com.dzc.mastercontrol.config.MasterControlNacosProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * 启动时从 Nacos 3 AI Registry 拉取全部 A2A Agent 卡片，生成不可变目录。
 * 总控只支持 Nacos 发现：未配置地址、连接失败或一个可用卡片都没有时启动失败。
 */
@Slf4j
@Component
public class NacosAgentCatalog implements RemoteAgentCatalog, InitializingBean {

    private static final int PAGE_SIZE = 100;

    private final AiService aiService;
    private volatile Map<String, DiscoveredAgent> snapshot = Map.of();

    public NacosAgentCatalog(MasterControlNacosProperties properties) {
        if (!properties.enabled()) {
            throw new IllegalStateException("必须配置 NACOS_SERVER_ADDR，mastercontrol 仅支持 Nacos 发现");
        }
        this.aiService = createAiService(properties);
    }

    @Override
    public void afterPropertiesSet() {
        Map<String, DiscoveredAgent> loaded = load();
        if (loaded.isEmpty()) {
            throw new IllegalStateException("Nacos 未发现任何可用的 A2A Agent，请确认三个 Agent 已注册到同一命名空间");
        }
        this.snapshot = Map.copyOf(loaded);
        log.info("已从 Nacos 发现 A2A Agent：{}", loaded.values().stream()
                .map(agent -> agent.name() + "(" + agent.interfaces().stream()
                        .map(DiscoveredInterface::protocol).collect(Collectors.joining(",")) + ")")
                .sorted()
                .collect(Collectors.joining(", ")));
    }

    @Override
    public Optional<DiscoveredAgent> find(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(snapshot.get(name.strip()));
    }

    @Override
    public List<DiscoveredAgent> all() {
        return snapshot.values().stream()
                .sorted(Comparator.comparing(DiscoveredAgent::name))
                .toList();
    }

    @Override
    public String rosterDescription() {
        return all().stream().map(DiscoveredAgent::rosterLine).collect(Collectors.joining("\n"));
    }

    @PreDestroy
    public void shutdown() {
        try {
            aiService.shutdown();
        } catch (NacosException exception) {
            log.warn("关闭 Nacos 客户端失败", exception);
        }
    }

    private Map<String, DiscoveredAgent> load() {
        try {
            AgentService agentService = aiService.agent();
            AgentSearchRequest request = new AgentSearchRequest();
            request.setProtocolsAny(List.of("a2a"));
            request.setPageSize(PAGE_SIZE);
            Map<String, DiscoveredAgent> result = new LinkedHashMap<>();
            int pageNo = 1;
            Page<AgentSummary> page;
            do {
                request.setPageNo(pageNo);
                page = agentService.searchAgents(request);
                for (AgentSummary summary : pageItems(page)) {
                    loadAgent(agentService, summary, result);
                }
                pageNo++;
            } while (pageNo <= page.getPagesAvailable());
            return result;
        } catch (NacosException exception) {
            throw new IllegalStateException("从 Nacos 发现 A2A Agent 失败", exception);
        }
    }

    private void loadAgent(AgentService agentService, AgentSummary summary,
            Map<String, DiscoveredAgent> result) throws NacosException {
        if (summary == null || summary.getAgentName() == null) {
            return;
        }
        AgentCardDetailInfo detail;
        try {
            detail = agentService.getAgentCard(summary.getAgentName());
        } catch (NacosException exception) {
            if (exception.getErrCode() == NacosException.NOT_FOUND) {
                log.debug("Nacos 上没有可用的 A2A 卡片，跳过 agent={}", summary.getAgentName());
                return;
            }
            throw exception;
        }
        NacosCardMapper.map(detail).ifPresentOrElse(
                agent -> result.put(agent.name(), agent),
                () -> log.warn("跳过没有可用 JSONRPC 接口的智能体，agent={}", summary.getAgentName()));
    }

    private static List<AgentSummary> pageItems(Page<AgentSummary> page) {
        if (page == null || page.getPageItems() == null) {
            return List.of();
        }
        return new ArrayList<>(page.getPageItems());
    }

    private static AiService createAiService(MasterControlNacosProperties properties) {
        Properties client = new Properties();
        client.setProperty(PropertyKeyConst.SERVER_ADDR, properties.serverAddr());
        client.setProperty("nacos.server.grpc.port.offset", properties.grpcPortOffset());
        if (!properties.namespace().isEmpty()) {
            client.setProperty(PropertyKeyConst.NAMESPACE, properties.namespace());
        }
        client.setProperty(PropertyKeyConst.USERNAME, properties.username());
        if (!properties.password().isEmpty()) {
            client.setProperty(PropertyKeyConst.PASSWORD, properties.password());
        }
        try {
            return AiFactory.createAiService(client);
        } catch (NacosException exception) {
            throw new IllegalStateException("创建 Nacos 客户端失败，NACOS_SERVER_ADDR=" + properties.serverAddr(),
                    exception);
        }
    }
}
