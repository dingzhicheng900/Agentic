package com.dzc.a2aagents.order;

import com.dzc.a2aagents.protocol025.A2a025Controller;
import io.a2a.server.requesthandlers.JSONRPCHandler;
import io.a2a.spec.InternalError;
import io.a2a.spec.Message;
import io.a2a.spec.MessageSendParams;
import io.a2a.spec.SendStreamingMessageRequest;
import io.a2a.spec.SendStreamingMessageResponse;
import io.a2a.spec.TextPart;
import io.a2a.util.Utils;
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

/** 客户端断开导致写响应失败时，0.2.5 控制器必须取消对 SDK 事件流的订阅。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"a2a.protocol=0.2.5", "spring.ai.openai.api-key=local-test"})
class OrderAgent025DisconnectTest {

    @Autowired
    private A2a025Controller controller;

    @MockitoBean
    private JSONRPCHandler jsonRpcHandler;

    @Test
    void cancelsSubscriptionWhenClientDisconnects() throws Exception {
        RecordingPublisher<SendStreamingMessageResponse> publisher = new RecordingPublisher<>();
        when(jsonRpcHandler.onMessageSendStream(any(SendStreamingMessageRequest.class))).thenReturn(publisher);
        Message message = new Message.Builder()
                .role(Message.Role.USER)
                .parts(new TextPart("查询订单 1024"))
                .build();
        MessageSendParams params = new MessageSendParams.Builder().message(message).build();
        String body = Utils.OBJECT_MAPPER.writeValueAsString(new SendStreamingMessageRequest("req-1", params));

        ResponseBodyEmitter emitter = controller.a2a(body, null, new MockHttpServletResponse());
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
