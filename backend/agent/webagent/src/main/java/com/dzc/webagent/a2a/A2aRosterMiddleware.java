package com.dzc.webagent.a2a;

import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import org.a2aproject.sdk.spec.AgentCard;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * 每轮推理把 Nacos 目录里的远端智能体名单渲染进 system prompt，作为 a2a_delegate 的选路依据。
 * 与 harness 自己的动态子任务名单同一思路：名单是推理时状态，不焊死在工具描述里。
 */
public class A2aRosterMiddleware implements MiddlewareBase {

    /** 名单上限：防提示词膨胀，超出部分由目录层截掉。 */
    static final int MAX_AGENTS = 20;

    private final A2aAgentCatalog catalog;

    public A2aRosterMiddleware(A2aAgentCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
        return Mono.just(currentPrompt + "\n\n" + render());
    }

    /**
     * 渲染名单块。读取快照失败（Nacos 不可达且无旧快照）时给占位文案而不是让整轮对话失败；
     * 快照过期触发的同步刷新最长等一次 Nacos 超时，名单稳定性优先于单轮延迟。
     */
    private String render() {
        Map<String, AgentCard> snapshot;
        try {
            snapshot = catalog.snapshot();
        } catch (RuntimeException exception) {
            return "<a2a_remote_agents>\n远端名单暂时不可用（Nacos 未响应），不要调用 a2a_delegate。\n</a2a_remote_agents>";
        }
        if (snapshot.isEmpty()) {
            return "<a2a_remote_agents>\n当前没有可委派的远端智能体，不要调用 a2a_delegate。\n</a2a_remote_agents>";
        }
        StringBuilder block = new StringBuilder("<a2a_remote_agents>\n以下远端智能体可经 a2a_delegate 委派（agent 参数用登记名）：\n");
        snapshot.entrySet().stream().limit(MAX_AGENTS).forEach(entry -> {
            AgentCard card = entry.getValue();
            block.append("- ").append(entry.getKey())
                    .append("：").append(card.description().isBlank() ? "（无描述）" : card.description().strip())
                    .append('\n');
        });
        if (snapshot.size() > MAX_AGENTS) {
            block.append("（其余 ").append(snapshot.size() - MAX_AGENTS).append(" 个省略）\n");
        }
        block.append("</a2a_remote_agents>");
        return block.toString();
    }
}
