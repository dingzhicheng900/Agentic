package com.dzc.webagent.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Hooks;
import reactor.core.publisher.Operators;
import reactor.util.context.Context;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CancellationException;

import static org.assertj.core.api.Assertions.assertThat;

/** Reactor 尾随错误钩子：agent 被中断后的两类尾随错误降为 debug，其余保持默认的 ERROR。 */
class AgentConfigTest {

    private final Logger reactorLog = (Logger) LoggerFactory.getLogger("reactor.core.publisher.Operators");
    private final Logger appLog = (Logger) LoggerFactory.getLogger(AgentConfig.class);
    private final ListAppender<ILoggingEvent> reactorEvents = new ListAppender<>();
    private final ListAppender<ILoggingEvent> appEvents = new ListAppender<>();
    private Level previousAppLevel;

    @BeforeEach
    void captureLogs() {
        // Reactor 3.9 的 onErrorDropped 是追加不是替换：前面的 Spring 测试上下文已经装过一份，
        // 先清掉再装这一个，断言才不依赖用例顺序。装上后不卸载，钩子无状态，留给后面的用例等价
        reactorEvents.start();
        appEvents.start();
        reactorLog.addAppender(reactorEvents);
        appLog.addAppender(appEvents);
        Hooks.resetOnErrorDropped();
        new AgentConfig().quietExpectedErrorsAfterInterrupt();
        // debug 事件只在 logger 级别允许时才会产生，根级别是 INFO，用例期间临时放开
        previousAppLevel = appLog.getLevel();
        appLog.setLevel(Level.DEBUG);
    }

    @AfterEach
    void releaseLogs() {
        reactorLog.detachAppender(reactorEvents);
        appLog.detachAppender(appEvents);
        appLog.setLevel(previousAppLevel);
        reactorEvents.stop();
        appEvents.stop();
    }

    @Test
    void expectedErrorsAfterInterruptAreQuiet() {
        drop(new CancellationException("Agent run cancelled"));
        // 真实结构是 UncheckedIOException 包着 IOException 再包 InterruptedException（阻塞读被 interrupt）
        drop(new UncheckedIOException(new IOException(new InterruptedException())));

        assertThat(reactorEvents.list).isEmpty();
        assertThat(appEvents.list).extracting(ILoggingEvent::getLevel).containsOnly(Level.DEBUG);
        assertThat(appEvents.list).hasSize(2);
    }

    @Test
    void otherDroppedErrorsKeepTheDefaultErrorLog() {
        IllegalStateException boom = new IllegalStateException("boom");

        drop(boom);

        assertThat(appEvents.list).isEmpty();
        assertThat(reactorEvents.list).hasSize(1);
        ILoggingEvent event = reactorEvents.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.ERROR);
        assertThat(event.getFormattedMessage()).isEqualTo("Operator called default onErrorDropped");
        assertThat(event.getThrowableProxy().getMessage()).isEqualTo("boom");
    }

    /** 走 Reactor 自己的入口，和真实场景里「订阅已取消后又来了错误」是同一条路径 */
    private static void drop(Throwable error) {
        Operators.onErrorDropped(error, Context.empty());
    }
}
