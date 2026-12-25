package com.dzc.webagent.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.dzc.webagent.config.AgentConfig;
import com.dzc.webagent.support.BaseIntegrationTest;
import io.agentscope.core.studio.StudioManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.DependsOn;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** AgentScope Studio 接入：默认不连接（bean 仍在，只为保证 HarnessAgent 排在它后面）；开启后 Studio 没起也不能拖垮启动。 */
class AgentScopeStudioConfigTest extends BaseIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @AfterEach
    void resetStudioManager() {
        // StudioManager 是进程级静态单例，用例之间不遗留状态
        if (StudioManager.isInitialized()) {
            StudioManager.shutdown();
        }
    }

    @Test
    void disabledByDefault() {
        assertThat(context.containsBean("agentScopeStudio")).isTrue();
        assertThat(StudioManager.isInitialized()).isFalse();
    }

    /** 没有真实 Studio 时测不出消息是否推送，这里守住顺序本身：去掉 @DependsOn 会让钩子静默失效 */
    @Test
    void harnessAgentIsBuiltAfterStudio() {
        Method harnessAgent = Arrays.stream(AgentConfig.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(Bean.class) && method.getName().equals("harnessAgent"))
                .findFirst()
                .orElseThrow();

        assertThat(harnessAgent.getAnnotation(DependsOn.class).value()).contains("agentScopeStudio");
    }

    @Test
    void unreachableStudioDoesNotBreakStartup() {
        Logger appLog = (Logger) LoggerFactory.getLogger(AgentScopeStudioConfig.class);
        ListAppender<ILoggingEvent> events = new ListAppender<>();
        events.start();
        appLog.addAppender(events);
        Level previousLevel = appLog.getLevel();
        try {
            // 端口 1 上不会有服务：连接被拒，SDK 重试后放弃
            var lifecycle = new AgentScopeStudioConfig()
                    .agentScopeStudio(true, "http://127.0.0.1:1", "webagent");

            assertThat(lifecycle).isNotNull();
            assertThat(StudioManager.isInitialized()).isFalse();
            assertThat(events.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains("http://127.0.0.1:1");
            });
        } finally {
            appLog.detachAppender(events);
            appLog.setLevel(previousLevel);
            events.stop();
        }
    }
}
