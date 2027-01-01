package com.dzc.expressagent.express.mapper;

import com.dzc.expressagent.express.entity.TrackingEvent;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.List;

import static com.dzc.expressagent.express.entity.table.TrackingEventTableDef.TRACKING_EVENT;

/** 轨迹节点表 CRUD。 */
public interface TrackingEventMapper extends BaseMapper<TrackingEvent> {

    /** 按运单取全部轨迹节点，按节点顺序升序。 */
    default List<TrackingEvent> findByWaybillId(String waybillId) {
        return selectListByQuery(QueryWrapper.create()
                .where(TRACKING_EVENT.WAYBILL_ID.eq(waybillId))
                .orderBy(TRACKING_EVENT.SEQ.asc()));
    }
}
