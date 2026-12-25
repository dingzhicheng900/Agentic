package com.dzc.webagent.config;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import io.agentscope.core.tool.ToolRequestConfig;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.subagent.DefaultAgentManager;
import io.agentscope.harness.agent.tool.AgentSpawnTool;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;

import static com.dzc.webagent.config.MeetingRoomAssistant.ID;

/**
 * 装饰主助手的原生委派工具，只在会议室调用中切换子任务管理器。
 * 仍由原生 spawn/send 驱动子任务，保留事件转发、取消传播和状态持久化。
 */
final class MeetingRoomDelegationTool extends ToolBase {

    private final ToolBase delegate;
    private final DefaultAgentManager manager;

    /** 沿用原工具名和参数协议，主模型仍通过 agent_spawn 或 agent_send 发起委派。 */
    static void install(Toolkit parent, DefaultAgentManager manager) {
        for (String name : List.of("agent_spawn", "agent_send")) {
            ToolBase original = (ToolBase) parent.getTool(name);
            parent.removeTool(name);
            parent.registerAgentTool(new MeetingRoomDelegationTool(original, manager));
        }
    }

    private MeetingRoomDelegationTool(ToolBase delegate, DefaultAgentManager manager) {
        super(ToolBase.builder()
                .name(delegate.getName())
                .description(delegate.getDescription() + " 会议室追问和选择继续用 agent_spawn，"
                        + "agent_id=meeting-room-assistant，保留本轮原话和已展示的候选顺序，无需 label。")
                .inputSchema(delegate.getParameters())
                .stateInjected(delegate.isStateInjected())
                .concurrencySafe(delegate.isConcurrencySafe())
                .readOnly(delegate.isReadOnly()));
        this.delegate = delegate;
        this.manager = manager;
    }

    @Override
    public boolean isTimeoutManaged() {
        return delegate.isTimeoutManaged();
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        // spawn 按角色 ID 分派，send 按上次回执里的完整 key 分派。会议室任务不分配 label。
        boolean spawn = getName().equals("agent_spawn");
        var input = param.getInput();
        String key = String.valueOf(input.get("agent_key")).trim();
        boolean meetingRoom = spawn ? ID.equals(input.get("agent_id")) : key.startsWith("agent:" + ID + ":");
        if (!meetingRoom) {
            return delegate.callAsync(param);
        }
        RuntimeContext parent = param.getRuntimeContext();
        if (parent == null || parent.getUserId() == null || parent.getUserId().isBlank()
                || parent.getSessionId() == null || parent.getSessionId().isBlank()) {
            return Mono.just(ToolResultBlock.error("会议室委派需要登录用户和会话。"));
        }
        // 原生 send 先查共享实例的缓存，命中时会跳过父会话的登记表。
        // 同一用户也可能打开多个对话，必须先确认当前对话登记过这个 key。
        if (!spawn && (parent.getAgentState() == null
                || !parent.getAgentState().getToolContext().getSpawnRegistry().containsKey(key))) {
            return Mono.just(ToolResultBlock.error("此会议室子任务不属于当前会话，请使用 agent_spawn。"));
        }

        var args = new HashMap<>(input);
        // label 参与持久会话键计算。去掉模型临时起的名字，才能稳定续接并按相同规则清理子会话。
        args.remove("label");
        String field = spawn ? "task" : "message";
        if (args.get(field) instanceof String task && !task.isBlank()) {
            args.put(field, meetingTask(parent, task));
        }
        // 只改本次调用的副本，避免影响同轮其他委派。保留服务端登录身份和父会话信息。
        RuntimeContext scoped = RuntimeContext.builder(parent)
                .put(AgentSpawnTool.CTX_AGENT_MANAGER, manager)
                // 超时后让框架尝试中断，避免预订自动转为后台任务。已完成的写入不会因此回滚。
                .put(AgentSpawnTool.CTX_FORCE_SYNC, true)
                // 不把本次 AG-UI 请求附带的前端工具带入会议室委派。
                .toolRequestConfig(ToolRequestConfig.NONE)
                .build();
        return delegate.callAsync(ToolCallParam.builder(param).input(args).runtimeContext(scoped).build());
    }

    /**
     * 给“明天”提供统一的日期基准。只补最近一条用户消息，避免父模型转述漏掉“只查”“到三点”等条件。
     * 历史候选由子会话自己恢复。A2UI 动作轮取到的是服务端注入的动作文本。
     */
    private static String meetingTask(RuntimeContext parent, String task) {
        String date = "当前日期 " + LocalDate.now(ZoneId.of("Asia/Shanghai")) + "，时区 Asia/Shanghai。\n";
        if (parent.getAgentState() == null) {
            return date + task;
        }
        String original = parent.getAgentState().getContext().reversed().stream()
                .filter(message -> message.getRole() == MsgRole.USER)
                .findFirst().map(Msg::getTextContent).orElse("");
        if (original.isBlank() || original.equals(task)) {
            return date + task;
        }
        return date + "主助手补充信息：" + task + "\n本轮用户原话（以此为准）：" + original;
    }
}
