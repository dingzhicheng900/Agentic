package com.dzc.webagent.observability;

import io.agentscope.core.studio.StudioManager;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * AgentScope Studio 接入（本地开发期可视化，替代 Phoenix）：默认关闭，配了 WEBAGENT_STUDIO_ENABLED=true 才初始化。
 * StudioManager 是进程级单例，一个 JVM 对应 Studio「项目」下的一个运行实例（run）：所有用户、所有会话的消息
 * 按时间汇入同一个 run，不按会话区分；要按会话看结构化链路，仍然用 OTel 那条通道。
 *
 * <p>初始化全部由 StudioManager 完成，这里只负责调用与收尾：向 Studio 注册 run、连 WebSocket、
 * 给之后构造的所有 agent 挂全局消息钩子（每次调用结束推送最终消息）、注册 TelemetryTracer。</p>
 *
 * <p><b>bean 始终存在</b>（没开启时是空壳）：消息钩子是「系统钩子」，AgentBase 只在构造 agent 时拷贝一次，
 * 所以它必须先于 HarnessAgent 初始化——AgentConfig 的 harnessAgent 用 @DependsOn 保证了这个顺序。</p>
 *
 * <p>与 {@link SanitizingSpanProcessor} 的白名单是两条互不相干的通道：TelemetryTracer 自带 OTLP exporter，
 * 把系统提示词、模型输入输出、思考过程、工具入参/结果带正文直接发给 Studio，不经过白名单；消息钩子推的
 * 也是完整消息。所以 Studio 只应指向本机、只在开发期开启。</p>
 */
@Slf4j
@Configuration
public class AgentScopeStudioConfig {

    /** run 在 Studio 的「项目」页按名称列出，带上启动时间好区分每次启动 */
    private static final DateTimeFormatter RUN_NAME_TIME = DateTimeFormatter.ofPattern("MMdd-HHmmss");

    /**
     * Studio 没起时连接被拒，SDK 重试 3 次不到 1 秒就放弃；地址不通时每次尝试要等满 10 秒连接超时，
     * 再加 WebSocket 的重连，留足余量再判定失败
     */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(60);

    @Bean
    public AgentScopeStudioLifecycle agentScopeStudio(
            @Value("${webagent.studio.enabled:false}") boolean enabled,
            @Value("${webagent.studio.url}") String url,
            @Value("${webagent.studio.project}") String project) {
        if (enabled) {
            connect(url, project);
        }
        return new AgentScopeStudioLifecycle();
    }

    private static void connect(String url, String project) {
        try {
            StudioManager.init()
                    .studioUrl(url)
                    // SDK 默认用 studioUrl 的 path 去 /v1/traces，根地址下得到的是相对路径；显式给全量地址
                    .tracingUrl(url.replaceAll("/+$", "") + "/v1/traces")
                    .project(project)
                    .runName("webagent-" + LocalDateTime.now().format(RUN_NAME_TIME))
                    .initialize()
                    .block(CONNECT_TIMEOUT);
            log.info("AgentScope Studio 已接入：{}（project={}，run={}）", url, project,
                    StudioManager.getConfig().getRunId());
        } catch (RuntimeException e) {
            // Studio 是开发期旁路：没起、地址不通都不能拖垮服务启动，这次运行不推送即可。
            // initialize() 失败时 SDK 自己会收尾（shutdown），不会留下挂了一半的钩子
            log.warn("AgentScope Studio 接入失败或超时（{}），本次运行不向 Studio 推送：{}", url, rootMessage(e));
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.toString();
    }

    /** 持有进程级 StudioManager 的收尾：应用关闭时断开 WebSocket，冲刷并关闭 TelemetryTracer 自己的 OTLP provider */
    public static final class AgentScopeStudioLifecycle {

        private AgentScopeStudioLifecycle() {
        }

        @PreDestroy
        void close() {
            if (StudioManager.isInitialized()) {
                StudioManager.shutdown();
            }
        }
    }
}
