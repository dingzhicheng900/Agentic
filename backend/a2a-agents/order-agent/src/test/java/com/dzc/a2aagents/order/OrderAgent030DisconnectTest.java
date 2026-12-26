package com.dzc.a2aagents.order;

import com.dzc.a2aagents.protocol030.A2a030Controller;
import org.a2aproject.sdk.compat03.A2A_v0_3;
import org.a2aproject.sdk.compat03.json.JsonUtil_v0_3;
import org.a2aproject.sdk.compat03.spec.JSONRPCError_v0_3;
import org.a2aproject.sdk.compat03.spec.MessageSendParams_v0_3;
import org.a2aproject.sdk.compat03.spec.SendStreamingMessageRequest_v0_3;
import org.a2aproject.sdk.compat03.spec.SendStreamingMessageResponse_v0_3;
import org.a2aproject.sdk.compat03.transport.jsonrpc.handler.JSONRPCHandler_v0_3;
import org.a2aproject.sdk.server.ServerCallContext;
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

/** 客户端断开导致写响应失败时，0.3 控制器必须取消对 compat 事件流的订阅。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"a2a.protocol=0.3", "spring.ai.openai.api-key=local-test"})
class OrderAgent030DisconnectTest {

    @Autowired
    private A2a030Controller controller;

    @MockitoBean
    private JSONRPCHandler_v0_3 jsonRpcHandler;

    @Test
    void cancelsSubscriptionWhenClientDisconnects() throws Exception {
        RecordingPublisher<SendStreamingMessageResponse_v0_3> publisher = new RecordingPublisher<>();
        when(jsonRpcHandler.onMessageSendStream(any(SendStreamingMessageRequest_v0_3.class),
                any(ServerCallContext.class))).thenReturn(publisher);
        MessageSendParams_v0_3 params = new MessageSendParams_v0_3.Builder()
                .message(A2A_v0_3.toUserMessage("查询订单 1024"))
                .build();
        String body = JsonUtil_v0_3.toJson(new SendStreamingMessageRequest_v0_3("req-1", params));

        ResponseBodyEmitter emitter = controller.a2a(body, null, new MockHttpServletResponse());
        // 模拟客户端断开后 emitter 已结束，再到达的事件写响应会失败并触发取消。
        emitter.complete();
        publisher.emit(new SendStreamingMessageResponse_v0_3("req-1", new JSONRPCError_v0_3(-32603, "测试事件", null)));

        assertTrue(publisher.cancelled.get(), "客户端断开后应取消 compat 事件流订阅");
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
