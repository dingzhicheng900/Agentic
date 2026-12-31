package com.dzc.webagent.config;

import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import com.dzc.meetingroom.repository.MeetingRoomRepository;
import com.dzc.meetingroom.repository.MyBatisMeetingRoomRepository;
import com.dzc.a2a.nacos.discovery.NacosAgentCatalog;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.webagent.a2a.A2aAgentCatalog;
import com.dzc.webagent.a2a.A2aDelegateTool;
import com.dzc.webagent.a2a.A2aRosterMiddleware;
import com.dzc.webagent.a2ui.A2uiCatalog;
import com.dzc.webagent.a2ui.A2uiValidator;
import com.dzc.webagent.a2ui.AskUserTool;
import com.dzc.webagent.a2ui.RenderA2uiTool;
import com.dzc.webagent.observability.AgentMetricsMiddleware;
import com.dzc.webagent.util.ClasspathSeeds;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.agui.adapter.AguiAdapterConfig;
import io.agentscope.core.agui.processor.AguiRequestProcessor;
import io.agentscope.core.agui.processor.AgentResolver;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.model.Model;
import io.agentscope.core.tracing.OtelTracingMiddleware;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import io.github.cdimascio.dotenv.Dotenv;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Hooks;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/**
 * AgentScope 装配：模型 + 单例 HarnessAgent + AG-UI 协议适配。
 * 单实例服务全部用户是官方设计：同一 (userId, sessionId) 请求引擎自动 FIFO 串行、跨会话并行，
 * 不需要 agent 注册表或自建会话锁；用户隔离靠 RuntimeContext(userId, sessionId) 定位状态槽位。
 */
@Slf4j
@Configuration
public class AgentConfig {

    /** 与 Reactor 默认钩子同名、同文案：其余尾随错误照旧打 ERROR，针对它的日志级别配置也仍然生效 */
    private static final Logger REACTOR_DROPPED = LoggerFactory.getLogger("reactor.core.publisher.Operators");

    /** main() 已通过 AppEnv.load() 加载 .env（带缓存），这里注册成 bean 供各处按类型注入 */
    @Bean
    public Dotenv dotenv() {
        return AppEnv.load();
    }

    @Bean
    public OpenAIChatModel openAiChatModel(Dotenv dotenv) {
        // stream(true) 必须开：否则模型一次返回完整响应，事件流里没有 delta 可推给前端
        return OpenAIChatModel.builder()
                .apiKey(required(dotenv, "OPENAI_API_KEY"))
                .baseUrl(required(dotenv, "OPENAI_BASE_URL"))
                .modelName(AppEnv.firstNonBlank(dotenv.get("OPENAI_MODEL"), "gpt-4.1-mini"))
                .stream(true)
                .build();
    }

    /**
     * 首次启动把人设与子 agent spec 母版落盘到 workspace，保留已存在的工作区文件。
     * 动态扫描按 subagents/&lt;id&gt;.md 的文件名发现角色。觅室小助的正文每次调用时重读，
     * 其工具白名单、迭代上限和温度由 MeetingRoomAssistant 在构建时读取。
     */
    static void seedWorkspace(Path workspace) {
        ClasspathSeeds.seedIfAbsent(workspace, "AGENTS.md", "/prompts/AGENTS.md");
        ClasspathSeeds.seedIfAbsent(workspace.resolve("subagents"), "researcher.md", "/prompts/subagents/researcher.md");
        ClasspathSeeds.seedIfAbsent(workspace.resolve("subagents"), "meeting-room-assistant.md",
                "/prompts/subagents/meeting-room-assistant.md");
    }

    // 会议室子 agent 在独立模块 meetingroom 里：存储与服务两个 bean 由 webagent 装配

    /** 会议室数据存 PostgreSQL（meetingroom 模块的 MyBatis-Flex 实现）；写操作在事务内锁房间行完成。 */
    @Bean
    public MeetingRoomRepository meetingRoomRepository(MeetingRoomMapper roomMapper,
                                                       BookingMapper bookingMapper,
                                                       PlatformTransactionManager transactionManager) {
        return new MyBatisMeetingRoomRepository(roomMapper, bookingMapper, new TransactionTemplate(transactionManager));
    }

    /** 例：所有相对日期与时间都按 Asia/Shanghai 解释。 */
    @Bean
    public MeetingRoomService meetingRoomService(MeetingRoomRepository repository) {
        return new MeetingRoomService(repository, Clock.system(ZoneId.of("Asia/Shanghai")));
    }

    @Bean(destroyMethod = "close")
    @DependsOn({"webAgentOpenTelemetry", "agentScopeStudio"})
    public MeetingRoomAssistant meetingRoomAssistant(Model model,
                                                     @Value("${webagent.data-dir}") String dataDir,
                                                     AgentMetricsMiddleware metricsMiddleware,
                                                     MeetingRoomService service) {
        Path workspace = Paths.get(dataDir).resolve("workspace");
        seedWorkspace(workspace);
        return new MeetingRoomAssistant(model, workspace, metricsMiddleware, service);
    }

    /**
     * destroyMethod="close"：应用关闭时释放 agent（与 quickstart 的 @Cleanup 同语义）。
     * 会话状态默认存 agentscope.state.home 指向的数据目录（main() 已设置），按 (userId, sessionId) 恢复。
     * A2UI 工具在构建后经 getToolkit() 注册：内置工具（read_file / execute 等）是 harness 建好的，
     * 会议室工具只装在觅室小助上，父级与通用子任务均不继承。
     * 必须排在 agentScopeStudio 之后：Studio 的消息钩子是系统钩子，AgentBase 只在构造时拷贝一次。
     */
    @Bean(destroyMethod = "close")
    @DependsOn({"webAgentOpenTelemetry", "agentScopeStudio"})
    public HarnessAgent harnessAgent(Model model,
                                     @Value("${webagent.data-dir}") String dataDir,
                                     A2uiValidator a2uiValidator,
                                     A2uiCatalog a2uiCatalog,
                                     AgentMetricsMiddleware metricsMiddleware,
                                     MeetingRoomAssistant meetingRoomAssistant,
                                     NacosAgentCatalog a2aAgentCatalog,
                                     HttpClient a2aHttpClient) {
        Path workspace = Paths.get(dataDir).resolve("workspace");
        List<MiddlewareBase> middlewares = new ArrayList<>();
        middlewares.add(new OtelTracingMiddleware());
        middlewares.add(metricsMiddleware);
        A2aAgentCatalog a2aCatalog = a2aAgentCatalog::snapshot;
        if (a2aAgentCatalog.isEnabled()) {
            middlewares.add(new A2aRosterMiddleware(a2aCatalog));
        }
        HarnessAgent agent = HarnessAgent.builder()
                .name("web-agent")
                // 人设不设在代码里：全部来自 workspace/AGENTS.md（官方每轮注入，改完下次 call 生效，不用重启）
                .model(model)
                .workspace(workspace)
                // 上下文压缩：30 条触发摘要，保留最近 10 条原文；配了它模型 context_length_exceeded 时才会自动压缩重试
                .compaction(CompactionConfig.builder()
                        .triggerMessages(30)
                        .keepMessages(10)
                        .build())
                .middlewares(List.copyOf(middlewares))
                .build();
        meetingRoomAssistant.installOn(agent);
        agent.getToolkit().registerAgentTool(new AskUserTool(a2uiValidator));
        agent.getToolkit().registerAgentTool(new RenderA2uiTool(a2uiCatalog, a2uiValidator));
        // A2A 委派：灰度开关 = NACOS_SERVER_ADDR（目录未启用则空转），工具与名单中间件一并关闭
        if (a2aAgentCatalog.isEnabled()) {
            agent.getToolkit().registerAgentTool(new A2aDelegateTool(a2aCatalog, a2aHttpClient));
            log.info("已注册 a2a_delegate 工具，远端名单来自 Nacos {}", a2aAgentCatalog.getServerAddr());
        }
        return agent;
    }

    /** A2A 出站客户端：2 秒连接超时、禁止重定向；HttpClient 实现了 AutoCloseable，由容器负责关闭。 */
    @Bean(destroyMethod = "close")
    public HttpClient a2aHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** A2UI 官方基础目录（resources/a2ui/catalog.json）：校验器与 render_a2ui 工具描述共用 */
    @Bean
    public A2uiCatalog a2uiCatalog() {
        return new A2uiCatalog();
    }

    /** 官方 schema 校验器：事件流插快照与两个工具的返回共用同一结论 */
    @Bean
    public A2uiValidator a2uiValidator(A2uiCatalog a2uiCatalog) {
        return new A2uiValidator(a2uiCatalog);
    }

    /**
     * AG-UI 适配配置。enableReasoning 官方默认关闭（不出思考过程），这里打开以保留前端的思考过程展示；
     * 其余保持官方默认：前端工具同名优先合并、不发 token usage、RUN_ERROR 后不补 RUN_FINISHED。
     */
    @Bean
    public AguiAdapterConfig aguiAdapterConfig() {
        return AguiAdapterConfig.builder()
                .enableReasoning(true)
                .build();
    }

    /**
     * AG-UI 请求处理器：单例（内部按 thread 记录未决 interrupt，供 resume 恢复），每次请求用它驱动单例 HarnessAgent。
     * 不走官方 starter 的自动端点，由 ChatController 自己暴露端点，才能保住 404/409 的 HTTP 语义、并发闸门与消息落库。
     */
    @Bean
    public AguiRequestProcessor aguiRequestProcessor(HarnessAgent agent, AguiAdapterConfig config) {
        return AguiRequestProcessor.builder()
                .agentResolver(new AgentResolver() {
                    /** 只有一个 agent：agentId、threadId、userId 取到谁无关 */
                    @Override
                    public Agent resolveAgent(String agentId, String threadId) {
                        return agent;
                    }

                    /** 对话上下文恒由 AgentScope 自管：返回 true，processor 就只把本轮新增消息喂给 agent */
                    @Override
                    public boolean hasMemory(RuntimeContext runtimeContext) {
                        return true;
                    }
                })
                .config(config)
                // userId 只认服务端登录态：ChatService 把它放在请求的 nativeRequest 槽位里带过来，这里注入 RuntimeContext
                .runtimeContextResolver(request ->
                        RuntimeContext.builder().userId((String) request.getNativeRequest()).build())
                .build();
    }

    /**
     * agent 被中断后（用户点停止、断开 SSE），AgentScope 内部管道还会尾随两类「订阅已取消后才到达」的错误：
     * RunControl 取消产生的 CancellationException、阻塞读被 interrupt 产生的 InterruptedException。
     * Reactor 对尾随错误默认打 ERROR 并带堆栈，这是预期现象的噪声，这里降为 debug，其余尾随错误照默认打 ERROR
     * （装了钩子 Reactor 就不再走默认日志，所以这一条得自己补）。
     * 钩子是 JVM 全局的，且 Reactor 3.9 的 onErrorDropped 是追加不是替换：
     * 靠单例 bean 的 @PostConstruct 保证整个 JVM 只装一次，装第二次同一条错误就会打两遍。
     */
    @PostConstruct
    void quietExpectedErrorsAfterInterrupt() {
        Hooks.onErrorDropped(error -> {
            if (isExpectedAfterInterrupt(error)) {
                log.debug("agent 中断后的尾随错误（预期）：{}", error.toString());
                return;
            }
            REACTOR_DROPPED.error("Operator called default onErrorDropped", error);
        });
    }

    private static boolean isExpectedAfterInterrupt(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InterruptedException) {
                return true;
            }
        }
        return error instanceof CancellationException;
    }

    private static String required(Dotenv dotenv, String key) {
        String value = dotenv.get(key);
        if (AppEnv.notBlank(value)) {
            return value;
        }
        throw new IllegalStateException("缺少配置 " + key + "：请在 agent/.env 中填写（模板见 .env.example）");
    }
}
