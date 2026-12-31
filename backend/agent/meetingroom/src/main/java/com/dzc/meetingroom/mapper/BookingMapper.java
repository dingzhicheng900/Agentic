package com.dzc.meetingroom.mapper;

import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.enums.BookingStatus;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryCondition;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.List;

import static com.dzc.meetingroom.entity.table.BookingTableDef.BOOKING;

public interface BookingMapper extends BaseMapper<Booking> {

    /** 查询空房和写入前检查冲突使用同一规则，相邻时段不重叠。 */
    static QueryCondition activeOverlap(TimeSlot slot) {
        return BOOKING.STATUS.eq(BookingStatus.ACTIVE)
                .and(BOOKING.BOOKING_DATE.eq(slot.date()))
                .and(BOOKING.START_TIME.lt(slot.endTime()))
                .and(BOOKING.END_TIME.gt(slot.startTime()));
    }

    default List<Booking> findOverlapping(String roomId, TimeSlot slot) {
        return selectListByQuery(QueryWrapper.create()
                .where(BOOKING.ROOM_ID.eq(roomId))
                .and(activeOverlap(slot)));
    }

    default Booking lockById(String bookingId) {
        return selectOneByQuery(QueryWrapper.create().where(BOOKING.ID.eq(bookingId)).forUpdate());
    }
}
