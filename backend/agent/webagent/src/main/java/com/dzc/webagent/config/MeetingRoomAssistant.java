package com.dzc.webagent.config;

import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.tool.BookMeetingRoomTool;
import com.dzc.meetingroom.tool.CancelMeetingRoomBookingTool;
import com.dzc.meetingroom.tool.MeetingRoomQueryTool;
import com.dzc.meetingroom.tool.RescheduleMeetingRoomBookingTool;
import com.dzc.webagent.observability.AgentMetricsMiddleware;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tracing.OtelTracingMiddleware;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.gateway.SessionIdUtils;
import io.agentscope.harness.agent.middleware.SubagentEntry;
import io.agentscope.harness.agent.subagent.AgentSpecLoader;
import io.agentscope.harness.agent.subagent.DefaultAgentManager;
import io.agentscope.harness.agent.subagent.SubagentDeclaration;
import io.agentscope.harness.agent.tools.ToolsConfig;
import org.springframework.core.io.ClassPathResource;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * 觅室小助使用独立的 Harness 和工具集。所有用户复用同一个实例，
 * AgentScope 按登录用户和子会话 ID 恢复历史，实例字段里不能保存某次查询的候选或预订编号。
 *
 * <p>委派流程和版本限制见 webagent/docs/meeting-room-delegation.md。
 */
public final class MeetingRoomAssistant implements AutoCloseable {

    static final String ID = "meeting-room-assistant";
    private final HarnessAgent child;
    private final SubagentEntry entry;

    MeetingRoomAssistant(Model model, Path workspace, AgentMetricsMiddleware metrics, MeetingRoomService service) {
        // 默认子任务从父工具集复制工具。若在父级注册预订工具，主助手和通用子任务也能直接预订。
        Toolkit tools = new Toolkit();
        tools.registerAgentTool(new MeetingRoomQueryTool(service));
        tools.registerAgentTool(new BookMeetingRoomTool(service));
        tools.registerAgentTool(new CancelMeetingRoomBookingTool(service));
        tools.registerAgentTool(new RescheduleMeetingRoomBookingTool(service));

        // 只开放 Java 已注册且角色声明允许的工具，防止默认工具或额外的声明扩大权限。
        SubagentDeclaration spec = loadSpec(workspace);
        ToolsConfig allowed = new ToolsConfig();
        allowed.setStrictAllow(true);
        allowed.setDefaultToolsEnabled(false);
        allowed.setAllow(tools.getToolNames().stream().filter(spec.getTools()::contains).toList());
        child = HarnessAgent.builder()
                .name(ID)
                .model(model)
                .workspace(workspace.resolve("agents").resolve(ID).resolve("workspace"))
                .toolkit(tools)
                .toolsConfig(allowed)
                .disableSubagents()
                // 关闭长期记忆的提取和整理，仍保留本会话的消息及工具结果，供“就订第二个”续用。
                .disableMemoryHooks()
                .disableWorkspaceContext()
                .disableAtPathExpansion()
                .disableDynamicSkills()
                .disableDefaultWorkspaceSkills()
                .enablePendingToolRecovery(true)
                .maxIters(spec.getSteps())
                .generateOptions(GenerateOptions.builder().temperature(spec.getTemperature()).build())
                .middlewares(List.of(new OtelTracingMiddleware(), metrics, new MeetingPrompt(workspace, continuation())))
                .build();

        // AgentScope 2.0.5 的 Markdown 解析器忽略 persistSession，subagentFactory 重载也不接受声明。
        // 在同一条目里同时提供实例工厂和持久化声明，让原生 spawn 能按父会话找回历史。
        SubagentDeclaration persistent = SubagentDeclaration.builder()
                .name(ID).description(spec.getDescription()).persistSession(true).build();
        entry = new SubagentEntry(ID, spec.getDescription(), ignored -> child, persistent);
    }

    /** 在主 Harness 构建完成后安装，保留其他子任务使用的默认管理器。 */
    void installOn(HarnessAgent parent) {
        DefaultAgentManager manager = new DefaultAgentManager(List.of(entry), parent.getWorkspaceManager());
        MeetingRoomDelegationTool.install(parent.getToolkit(), manager);
    }

    /** 删除网页会话时只清理对应的对话状态，已经建好的预订由会议室业务单独管理。 */
    public void clearContext(String userId, String parentSessionId) {
        // 与 AgentSpawnTool 的无 label 持久会话算法保持一致。升级框架时需同时核对委派和清理两条路径。
        String sessionId = "sub-" + SessionIdUtils.deterministicHash(parentSessionId, ID);
        child.clearContext(userId, sessionId);
    }

    @Override
    public void close() {
        child.close();
    }

    private static SubagentDeclaration loadSpec(Path workspace) {
        Path file = workspace.resolve("subagents").resolve(ID + ".md");
        try {
            SubagentDeclaration spec = AgentSpecLoader.loadFromFile(file, workspace);
            if (spec == null || spec.getInlineAgentsBody() == null || spec.getInlineAgentsBody().isBlank()) {
                throw new IllegalStateException("缺少会议室子任务说明：" + file);
            }
            return spec;
        } catch (IOException e) {
            throw new UncheckedIOException("读取会议室子任务说明失败：" + file, e);
        }
    }

    /** 已经播种的旧版 spec 不会被覆盖，续接约定随程序一起加载。 */
    private static String continuation() {
        try {
            return new ClassPathResource("prompts/meeting-room-continuation.md")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("读取会议室续接约定失败", e);
        }
    }

    /**
     * 每次组装系统提示词时重读工作区正文，再补上程序携带的续接规则。
     * 工具白名单、迭代上限和温度在构建 child 时确定，修改这些配置需要重建实例。
     */
    private record MeetingPrompt(Path workspace, String continuation) implements MiddlewareBase {
        @Override
        public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
            return Mono.just(currentPrompt + "\n" + loadSpec(workspace).getInlineAgentsBody() + "\n" + continuation);
        }
    }
}
