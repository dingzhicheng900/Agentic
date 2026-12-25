package com.dzc.meetingroom.enums;

/** 预订生命周期；取消保留记录，便于幂等与审计。 */
public enum BookingStatus {
    /** 预订有效，占用对应会议室的时间段。 */
    ACTIVE,
    /** 预订已取消，保留记录但不再占用时间段。 */
    CANCELED
}
