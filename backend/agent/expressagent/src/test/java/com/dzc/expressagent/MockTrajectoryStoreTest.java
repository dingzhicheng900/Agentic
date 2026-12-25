package com.dzc.expressagent;

import com.dzc.expressagent.express.MockTrajectoryStore;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 模拟轨迹库的播报格式与查无此单话术。 */
class MockTrajectoryStoreTest {

    private final MockTrajectoryStore store = new MockTrajectoryStore();

    @Test
    void describeContainsCarrierStatusAndNodes() {
        String text = store.describe("sf1234567890");
        assertTrue(text.startsWith("顺丰速运 SF1234567890"));
        assertTrue(text.contains("当前状态：已签收"));
        assertTrue(text.contains("[2026-12-21 08:05] 杭州市转运中心 到达杭州转运中心"));
    }

    @Test
    void describeNormalizesCaseAndSpaces() {
        assertEquals(store.describe("SF1234567890"), store.describe("  sf1234567890 "));
    }

    @Test
    void unknownNumberGivesFixedWordingInsteadOfFabrication() {
        String text = store.describe("XX0000000000");
        assertTrue(text.contains("查无此单"));
        assertFalse(text.contains("已签收"));
        assertEquals("查无此单：没有找到单号 XX0000000000 的轨迹记录，请核对单号后重试。", text);
    }
}
