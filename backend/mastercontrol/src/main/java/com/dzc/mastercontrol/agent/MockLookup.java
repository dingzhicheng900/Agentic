package com.dzc.mastercontrol.agent;

import java.time.Duration;

final class MockLookup {

    private MockLookup() {
    }

    // 用不同延迟模拟远端查询，让完成顺序与派发顺序相反。失败时响应框架的分支取消。
    static String find(String id, String expectedId, String value, int delayMillis) {
        if (!expectedId.equals(id)) {
            throw new IllegalStateException("模拟查询没有对应的编号");
        }
        try {
            Thread.sleep(Duration.ofMillis(delayMillis));
            return value;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模拟查询已取消", ex);
        }
    }
}
