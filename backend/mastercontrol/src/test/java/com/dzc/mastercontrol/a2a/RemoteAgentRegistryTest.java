package com.dzc.mastercontrol.a2a;

import com.dzc.mastercontrol.config.MasterControlA2aProperties;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 验证登记名到协议客户端与配置地址的分发，以及未知 Agent / 缺失配置的错误。 */
class RemoteAgentRegistryTest {

    private static final MasterControlA2aProperties.AgentEndpoint ORDER =
            new MasterControlA2aProperties.AgentEndpoint("0.2.5", "http://127.0.0.1:18101");
    private static final MasterControlA2aProperties.AgentEndpoint EXPRESS =
            new MasterControlA2aProperties.AgentEndpoint("0.3", "http://127.0.0.1:18111");
    private static final MasterControlA2aProperties.AgentEndpoint MEETING_ROOM =
            new MasterControlA2aProperties.AgentEndpoint("1.0", "http://127.0.0.1:18121");

    @Test
    void routesEachAgentToConfiguredProtocolClient() {
        RecordingClient client025 = new RecordingClient("0.2.5", "订单结果");
        RecordingClient client030 = new RecordingClient("0.3", "物流结果");
        RecordingClient client100 = new RecordingClient("1.0", "会议室结果");
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                new MasterControlA2aProperties(new MasterControlA2aProperties.Agents(ORDER, EXPRESS, MEETING_ROOM)),
                List.of(client025, client030, client100));

        assertThat(registry.ask("order", "1024", chunk -> { })).isEqualTo("订单结果");
        assertThat(registry.ask("express", "SF073921", chunk -> { })).isEqualTo("物流结果");
        assertThat(registry.ask("meeting-room", "10", chunk -> { })).isEqualTo("会议室结果");

        assertThat(client025.calls).containsExactly("http://127.0.0.1:18101|1024");
        assertThat(client030.calls).containsExactly("http://127.0.0.1:18111|SF073921");
        assertThat(client100.calls).containsExactly("http://127.0.0.1:18121|10");
    }

    @Test
    void rejectsUnknownAgent() {
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                new MasterControlA2aProperties(new MasterControlA2aProperties.Agents(ORDER, EXPRESS, MEETING_ROOM)),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThatThrownBy(() -> registry.ask("unknown", "x", chunk -> { }))
                .isInstanceOf(RemoteAgentException.class)
                .hasMessageContaining("不支持该智能体");
    }

    @Test
    void rejectsMissingConfigurationAndUnsupportedProtocol() {
        RemoteAgentRegistry missingAgents = new RemoteAgentRegistry(new MasterControlA2aProperties(null),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThatThrownBy(() -> missingAgents.ask("order", "1024", chunk -> { }))
                .isInstanceOf(RemoteAgentException.class)
                .hasMessageContaining("未配置远端智能体");

        MasterControlA2aProperties.AgentEndpoint blankUrl =
                new MasterControlA2aProperties.AgentEndpoint("0.2.5", " ");
        RemoteAgentRegistry blank = new RemoteAgentRegistry(
                new MasterControlA2aProperties(new MasterControlA2aProperties.Agents(blankUrl, EXPRESS, MEETING_ROOM)),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThatThrownBy(() -> blank.ask("order", "1024", chunk -> { }))
                .isInstanceOf(RemoteAgentException.class)
                .hasMessageContaining("未配置远端智能体");

        RemoteAgentRegistry unsupported = new RemoteAgentRegistry(
                new MasterControlA2aProperties(new MasterControlA2aProperties.Agents(ORDER, EXPRESS, MEETING_ROOM)),
                List.of(new RecordingClient("0.2.5", "ok")));
        assertThatThrownBy(() -> unsupported.ask("express", "SF073921", chunk -> { }))
                .isInstanceOf(RemoteAgentException.class)
                .hasMessageContaining("不支持的远端协议版本");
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
