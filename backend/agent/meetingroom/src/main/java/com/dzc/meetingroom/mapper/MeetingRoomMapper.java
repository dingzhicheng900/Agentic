package com.dzc.meetingroom.mapper;

import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.List;

import static com.dzc.meetingroom.entity.table.BookingTableDef.BOOKING;
import static com.dzc.meetingroom.entity.table.MeetingRoomTableDef.MEETING_ROOM;

public interface MeetingRoomMapper extends BaseMapper<MeetingRoom> {

    default List<MeetingRoom> findAvailable(TimeSlot slot, int minAttendees) {
        QueryWrapper occupiedRooms = QueryWrapper.create()
                .select(BOOKING.ROOM_ID).from(BOOKING)
                .where(BookingMapper.activeOverlap(slot));
        return selectListByQuery(QueryWrapper.create()
                .where(MEETING_ROOM.ACTIVE.eq(true))
                .and(MEETING_ROOM.CAPACITY.ge(minAttendees))
                .and(MEETING_ROOM.ID.notIn(occupiedRooms))
                .orderBy(MEETING_ROOM.CAPACITY.asc(), MEETING_ROOM.ROOM_NUMBER.asc()));
    }

    /** 即使房间还没有预订，也能通过房间行串行执行该房间的冲突检查和写入。 */
    default MeetingRoom lockById(String roomId) {
        return selectOneByQuery(QueryWrapper.create().where(MEETING_ROOM.ID.eq(roomId)).forUpdate());
    }
}
