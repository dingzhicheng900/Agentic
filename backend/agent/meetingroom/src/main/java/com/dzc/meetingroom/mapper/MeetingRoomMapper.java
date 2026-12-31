package com.dzc.meetingroom.mapper;

import com.dzc.meetingroom.entity.MeetingRoom;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.List;

import static com.dzc.meetingroom.entity.table.MeetingRoomTableDef.MEETING_ROOM;

/** 会议室表 CRUD。 */
public interface MeetingRoomMapper extends BaseMapper<MeetingRoom> {

    /** 按 id 升序读全部房间。 */
    default List<MeetingRoom> listAll() {
        return selectListByQuery(QueryWrapper.create().orderBy(MEETING_ROOM.ID.asc()));
    }

    /** 事务内锁定全部房间行，复刻原单把锁内的读改写语义。 */
    default List<MeetingRoom> lockAll() {
        return selectListByQuery(QueryWrapper.create().orderBy(MEETING_ROOM.ID.asc()).forUpdate());
    }
}
