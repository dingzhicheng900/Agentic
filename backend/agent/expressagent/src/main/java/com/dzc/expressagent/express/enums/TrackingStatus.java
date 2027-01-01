package com.dzc.expressagent.express.enums;

/** 轨迹统一状态码（ULSC 子集）；事件表与运单当前状态共用。 */
public enum TrackingStatus {
    /** 已揽收。 */
    PICKED_UP,
    /** 离开网点或中转中心。 */
    DEPARTED_FROM_HUB,
    /** 到达网点或中转中心。 */
    ARRIVED_AT_HUB,
    /** 派送中。 */
    OUT_FOR_DELIVERY,
    /** 已签收，终态。 */
    DELIVERED,
    /** 异常或疑难。 */
    EXCEPTION,
    /** 退回寄件人，终态。 */
    RETURNED_TO_SENDER
}
