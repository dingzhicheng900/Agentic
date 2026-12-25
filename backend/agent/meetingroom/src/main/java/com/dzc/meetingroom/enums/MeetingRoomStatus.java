package com.dzc.meetingroom.enums;

/** 会议室工具的统一业务状态；查询失败与无房必须区分。 */
public enum MeetingRoomStatus {
    /** 查询到符合要求的空闲会议室。 */
    FOUND,
    /** 所有已查询时间段都没有符合要求的空房。 */
    EMPTY,
    /** 预订成功。 */
    BOOKED,
    /** 预订已取消。 */
    CANCELED,
    /** 预订已改期。 */
    RESCHEDULED,
    /** 工具参数缺失、格式错误或业务校验不通过。 */
    INVALID_ARGUMENT,
    /** 房间不可用、时间冲突或与现有预订冲突。 */
    CONFLICT,
    /** 指定预订不存在。 */
    NOT_FOUND,
    /** 当前用户无权操作该预订。 */
    FORBIDDEN,
    /** 会议室数据源读取失败，不能当作无房处理。 */
    SOURCE_FAILURE
}
