package com.dzc.meetingroom.mapper;

import com.dzc.meetingroom.entity.Booking;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.List;

import static com.dzc.meetingroom.entity.table.BookingTableDef.BOOKING;

/** 预订表 CRUD。 */
public interface BookingMapper extends BaseMapper<Booking> {

    /** 按 id 升序读全部预订。 */
    default List<Booking> listAll() {
        return selectListByQuery(QueryWrapper.create().orderBy(BOOKING.ID.asc()));
    }
}
