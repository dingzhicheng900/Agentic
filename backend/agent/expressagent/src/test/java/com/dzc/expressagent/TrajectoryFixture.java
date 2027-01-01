package com.dzc.expressagent;

import com.dzc.expressagent.express.entity.Carrier;
import com.dzc.expressagent.express.entity.TrackingEvent;
import com.dzc.expressagent.express.entity.Waybill;
import com.dzc.expressagent.express.enums.TrackingStatus;
import com.dzc.expressagent.express.mapper.CarrierMapper;
import com.dzc.expressagent.express.mapper.TrackingEventMapper;
import com.dzc.expressagent.express.mapper.WaybillMapper;
import com.dzc.expressagent.express.service.TrajectoryService;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 轨迹测试数据：与 schema.sql 的 4 个种子单号一致，mapper 全部 mock。 */
public final class TrajectoryFixture {

    private final WaybillMapper waybillMapper = mock(WaybillMapper.class);
    private final CarrierMapper carrierMapper = mock(CarrierMapper.class);
    private final TrackingEventMapper trackingEventMapper = mock(TrackingEventMapper.class);

    private final List<Carrier> carriers = List.of(
            new Carrier("sf", "顺丰速运", true),
            new Carrier("yto", "圆通速递", true),
            new Carrier("jd", "京东物流", true),
            new Carrier("zto", "中通快递", true));

    private final List<Waybill> waybills = List.of(
            new Waybill("00000000-0000-4000-8000-000000000001", "SF1234567890", "sf",
                    TrackingStatus.DELIVERED, 1797729120000L, 1797849840000L),
            new Waybill("00000000-0000-4000-8000-000000000002", "YTO9876543210", "yto",
                    TrackingStatus.OUT_FOR_DELIVERY, 1797822120000L, 1797902100000L),
            new Waybill("00000000-0000-4000-8000-000000000003", "JD7788990011", "jd",
                    TrackingStatus.ARRIVED_AT_HUB, 1797892200000L, 1797906000000L),
            new Waybill("00000000-0000-4000-8000-000000000004", "ZTO5566778899", "zto",
                    TrackingStatus.PICKED_UP, 1797901500000L, 1797901500000L));

    private final Map<String, List<TrackingEvent>> eventsByWaybill = Map.of(
            "00000000-0000-4000-8000-000000000001", List.of(
                    event("11111111-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000001",
                            1, 1797729120000L, TrackingStatus.PICKED_UP, "已揽收", "广东省深圳市南山区"),
                    event("11111111-0000-4000-8000-000000000002", "00000000-0000-4000-8000-000000000001",
                            2, 1797774000000L, TrackingStatus.DEPARTED_FROM_HUB, "离开深圳市，发往杭州转运中心", "深圳市转运中心"),
                    event("11111111-0000-4000-8000-000000000003", "00000000-0000-4000-8000-000000000001",
                            3, 1797811500000L, TrackingStatus.ARRIVED_AT_HUB, "到达杭州转运中心", "杭州市转运中心"),
                    event("11111111-0000-4000-8000-000000000004", "00000000-0000-4000-8000-000000000001",
                            4, 1797837600000L, TrackingStatus.OUT_FOR_DELIVERY, "到达网点，正在派送", "杭州市西湖区文新网点"),
                    event("11111111-0000-4000-8000-000000000005", "00000000-0000-4000-8000-000000000001",
                            5, 1797849840000L, TrackingStatus.DELIVERED, "已签收，签收人：本人", "杭州市西湖区")),
            "00000000-0000-4000-8000-000000000002", List.of(
                    event("22222222-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000002",
                            1, 1797822120000L, TrackingStatus.PICKED_UP, "已揽收", "上海市浦东新区"),
                    event("22222222-0000-4000-8000-000000000002", "00000000-0000-4000-8000-000000000002",
                            2, 1797896880000L, TrackingStatus.ARRIVED_AT_HUB, "到达北京转运中心", "北京市转运中心"),
                    event("22222222-0000-4000-8000-000000000003", "00000000-0000-4000-8000-000000000002",
                            3, 1797902100000L, TrackingStatus.OUT_FOR_DELIVERY, "到达网点，正在派送", "北京市海淀区学院路网点")),
            "00000000-0000-4000-8000-000000000003", List.of(
                    event("33333333-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000003",
                            1, 1797892200000L, TrackingStatus.PICKED_UP, "已揽收", "北京市大兴区"),
                    event("33333333-0000-4000-8000-000000000002", "00000000-0000-4000-8000-000000000003",
                            2, 1797906000000L, TrackingStatus.ARRIVED_AT_HUB, "到达分拣中心，准备发往上海", "北京亚洲一号分拣中心")),
            "00000000-0000-4000-8000-000000000004", List.of(
                    event("44444444-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000004",
                            1, 1797901500000L, TrackingStatus.PICKED_UP, "已揽收", "浙江省杭州市西湖区")));

    public TrajectoryFixture() {
        when(waybillMapper.findByTrackingNo(anyString())).thenAnswer(call -> waybills.stream()
                .filter(waybill -> waybill.getTrackingNo().equals(call.getArgument(0)))
                .findFirst()
                .orElse(null));
        when(carrierMapper.selectOneById(anyString())).thenAnswer(call -> carriers.stream()
                .filter(carrier -> carrier.getCode().equals(call.getArgument(0)))
                .findFirst()
                .orElse(null));
        when(trackingEventMapper.findByWaybillId(anyString())).thenAnswer(call ->
                eventsByWaybill.getOrDefault(call.getArgument(0), List.of()));
    }

    public TrajectoryService service() {
        return new TrajectoryService(waybillMapper, carrierMapper, trackingEventMapper);
    }

    private static TrackingEvent event(String id, String waybillId, int seq, long eventTime,
                                       TrackingStatus status, String action, String location) {
        return new TrackingEvent(id, waybillId, seq, eventTime, status, action, location, eventTime);
    }
}
