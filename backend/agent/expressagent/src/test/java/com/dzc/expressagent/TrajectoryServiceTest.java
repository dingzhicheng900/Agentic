package com.dzc.expressagent;

import com.dzc.expressagent.express.service.TrajectoryService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 轨迹查询服务的播报格式、单号归一化与查无此单话术。 */
class TrajectoryServiceTest {

    private final TrajectoryService service = new TrajectoryFixture().service();

    @Test
    void describeContainsCarrierStatusAndNodes() {
        String text = service.describe("sf1234567890");
        assertTrue(text.startsWith("顺丰速运 SF1234567890"));
        assertTrue(text.contains("当前状态：已签收"));
        assertTrue(text.contains("[2026-12-21 08:05] 杭州市转运中心 到达杭州转运中心"));
    }

    @Test
    void describeNormalizesCaseAndSpaces() {
        assertEquals(service.describe("SF1234567890"), service.describe("  sf1234567890 "));
    }

    @Test
    void blankNumberAsksForCompleteTrackingNumber() {
        assertEquals("请提供完整的快递单号。", service.describe(null));
        assertEquals("请提供完整的快递单号。", service.describe(""));
        assertEquals("请提供完整的快递单号。", service.describe("   "));
    }

    @Test
    void invalidNumberAsksForSingleCompleteTrackingNumber() {
        String expected = "请一次提供一个完整、只含字母和数字的快递单号。";
        assertEquals(expected, service.describe("SF 1234 5678"));
        assertEquals(expected, service.describe("sd22 sd33"));
        assertEquals(expected, service.describe("sd 22 sd fgd"));
        assertEquals(expected, service.describe("SD22-33"));
        assertEquals(expected, service.describe("AB12"));
    }

    @Test
    void unknownNumberGivesFixedWordingInsteadOfFabrication() {
        String text = service.describe("XX0000000000");
        assertTrue(text.contains("查无此单"));
        assertFalse(text.contains("已签收"));
        assertEquals("查无此单：没有找到单号 XX0000000000 的轨迹记录，请核对单号后重试。", text);
    }
}
