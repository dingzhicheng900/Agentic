package com.dzc.expressagent.express.mapper;

import com.dzc.expressagent.express.entity.Waybill;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import static com.dzc.expressagent.express.entity.table.WaybillTableDef.WAYBILL;

/** 运单表 CRUD。 */
public interface WaybillMapper extends BaseMapper<Waybill> {

    /** 按归一化单号查运单，查不到返回 null。 */
    default Waybill findByTrackingNo(String trackingNo) {
        return selectOneByQuery(QueryWrapper.create().where(WAYBILL.TRACKING_NO.eq(trackingNo)));
    }
}
