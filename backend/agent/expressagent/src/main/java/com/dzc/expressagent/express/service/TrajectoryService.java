package com.dzc.expressagent.express.service;

import com.dzc.expressagent.express.entity.Carrier;
import com.dzc.expressagent.express.entity.TrackingEvent;
import com.dzc.expressagent.express.entity.Waybill;
import com.dzc.expressagent.express.mapper.CarrierMapper;
import com.dzc.expressagent.express.mapper.TrackingEventMapper;
import com.dzc.expressagent.express.mapper.WaybillMapper;
import com.dzc.expressagent.express.template.TrajectoryTemplate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 快递轨迹查询：按单号从 PostgreSQL 读取运单、承运商与轨迹节点，渲染为播报文本。 */
@Service
@RequiredArgsConstructor
public class TrajectoryService {

    private final WaybillMapper waybillMapper;
    private final CarrierMapper carrierMapper;
    private final TrackingEventMapper trackingEventMapper;

    /** 归一化单号：去空格、统一大写。 */
    public static String normalize(String trackingNo) {
        return trackingNo == null ? "" : trackingNo.trim().toUpperCase();
    }

    /** 播报文本：承运方、单号、当前状态与全部节点；查无此单时给固定话术，不编造。 */
    public String describe(String trackingNo) {
        String normalized = normalize(trackingNo);
        if (normalized.isEmpty()) {
            return TrajectoryTemplate.missingTrackingNo();
        }
        if (!normalized.matches("[A-Z0-9]{6,32}")) {
            return TrajectoryTemplate.invalidTrackingNo();
        }
        Waybill waybill = waybillMapper.findByTrackingNo(normalized);
        if (waybill == null) {
            return TrajectoryTemplate.notFound(normalized);
        }
        List<TrackingEvent> events = trackingEventMapper.findByWaybillId(waybill.getId());
        if (events.isEmpty()) {
            return TrajectoryTemplate.empty(normalized);
        }
        Carrier carrier = carrierMapper.selectOneById(waybill.getCarrierCode());
        if (carrier == null) {
            return TrajectoryTemplate.notFound(normalized);
        }
        return TrajectoryTemplate.render(waybill, carrier, events);
    }
}
