package com.dzc.a2aagents.order;

import com.dzc.a2aagents.protocol100.A2a100Controller;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageResponse;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.spec.InternalError;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 客户端断开导致写响应失败时，1.0 控制器必须取消对 SDK 事件流的订阅。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"a2a.protocol=1.0", "spring.ai.openai.api-key=local-test"})
class OrderAgent100DisconnectTest {

    @Autowired
    private A2a100Controller controller;

    @MockitoBean
    private JSONRPCHandler jsonRpcHandler;

    @Test
    void cancelsSubscriptionWhenClientDisconnects() throws Exception {
        RecordingPublisher<SendStreamingMessageResponse> publisher = new RecordingPublisher<>();
        when(jsonRpcHandler.onMessageSendStream(any(SendStreamingMessageRequest.class),
                any(ServerCallContext.class))).thenReturn(publisher);
        String body = """
                {"jsonrpc":"2.0","id":"req-1","method":"SendStreamingMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"查询订单 1024"}]}}}
                """;

        ResponseBodyEmitter emitter = controller.a2a(body, "1.0", new MockHttpServletResponse());
        // 模拟客户端断开后 emitter 已结束，再到达的事件写响应会失败并触发取消。
        emitter.complete();
        publisher.emit(new SendStreamingMessageResponse("req-1", new InternalError("测试事件")));

        assertTrue(publisher.cancelled.get(), "客户端断开后应取消 SDK 事件流订阅");
    }

    private static final class RecordingPublisher<T> implements Flow.Publisher<T> {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicReference<Flow.Subscriber<? super T>> subscriber = new AtomicReference<>();

        @Override
        public void subscribe(Flow.Subscriber<? super T> next) {
            subscriber.set(next);
            next.onSubscribe(new Flow.Subscription() {
                @Override
                public void request(long n) {
                }

                @Override
                public void cancel() {
                    cancelled.set(true);
                }
            });
        }

        void emit(T item) {
            subscriber.get().onNext(item);
        }
    }
}
