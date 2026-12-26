package com.dzc.mastercontrol.a2a;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 验证按 Nacos 卡片名称、协议接口与地址分发，以及未知 Agent / 不支持协议的错误。 */
class RemoteAgentRegistryTest {

    private static final DiscoveredAgent ORDER = discovered("order-agent", "0.2.5", "http://127.0.0.1:18101");
    private static final DiscoveredAgent EXPRESS = discovered("express-agent", "0.3", "http://127.0.0.1:18111");
    private static final DiscoveredAgent MEETING_ROOM =
            discovered("meeting-room-agent", "1.0", "http://127.0.0.1:18121");

    @Test
    void routesEachAgentToCardProtocolClient() {
        RecordingClient client025 = new RecordingClient("0.2.5", "订单结果");
        RecordingClient client030 = new RecordingClient("0.3", "物流结果");
        RecordingClient client100 = new RecordingClient("1.0", "会议室结果");
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                catalog(ORDER, EXPRESS, MEETING_ROOM),
                List.of(client025, client030, client100));

        assertThat(registry.ask("order-agent", "1024", chunk -> { })).isEqualTo("订单结果");
        assertThat(registry.ask("express-agent", "SF073921", chunk -> { })).isEqualTo("物流结果");
        assertThat(registry.ask("meeting-room-agent", "10", chunk -> { })).isEqualTo("会议室结果");

        assertThat(client025.calls).containsExactly("http://127.0.0.1:18101|1024");
        assertThat(client030.calls).containsExactly("http://127.0.0.1:18111|SF073921");
        assertThat(client100.calls).containsExactly("http://127.0.0.1:18121|10");
    }

    @Test
    void rejectsUnknownAgent() {
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                catalog(ORDER, EXPRESS, MEETING_ROOM),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThatThrownBy(() -> registry.ask("unknown", "x", chunk -> { }))
                .isInstanceOf(RemoteAgentException.class)
                .hasMessageContaining("未在 Nacos 发现该智能体");
    }

    @Test
    void rejectsUnsupportedProtocol() {
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                catalog(ORDER, EXPRESS, MEETING_ROOM),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThatThrownBy(() -> registry.ask("express-agent", "SF073921", chunk -> { }))
                .isInstanceOf(RemoteAgentException.class)
                .hasMessageContaining("不支持的远端协议版本");
    }

    @Test
    void exposesRosterFromCatalog() {
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                catalog(ORDER, EXPRESS, MEETING_ROOM),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThat(registry.rosterDescription())
                .contains("order-agent", "express-agent", "meeting-room-agent");
    }

    private static DiscoveredAgent discovered(String name, String protocol, String baseUrl) {
        return new DiscoveredAgent(name, name + " 描述", "1.0.0",
                List.of(new DiscoveredInterface(protocol, baseUrl + "/a2a", baseUrl)),
                List.of(new DiscoveredSkill("查询", "按参数查询")));
    }

    private static RemoteAgentCatalog catalog(DiscoveredAgent... agents) {
        List<DiscoveredAgent> all = List.of(agents);
        return new RemoteAgentCatalog() {
            @Override
            public Optional<DiscoveredAgent> find(String name) {
                return all.stream().filter(agent -> agent.name().equals(name)).findFirst();
            }

            @Override
            public List<DiscoveredAgent> all() {
                return all;
            }

            @Override
            public String rosterDescription() {
                return all.stream().map(DiscoveredAgent::rosterLine).collect(Collectors.joining("\n"));
            }
        };
    }

    private static final class RecordingClient implements RemoteAgentClient {
        private final String protocol;
        private final String answer;
        private final List<String> calls = new ArrayList<>();

        private RecordingClient(String protocol, String answer) {
            this.protocol = protocol;
            this.answer = answer;
        }

        @Override
        public String protocol() {
            return protocol;
        }

        @Override
        public String ask(String baseUrl, String task, Consumer<RemoteChunk> progress) {
            calls.add(baseUrl + "|" + task);
            return answer;
        }
    }
}
