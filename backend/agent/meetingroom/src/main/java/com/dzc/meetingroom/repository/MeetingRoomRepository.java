package com.dzc.meetingroom.repository;

import java.util.function.Function;

/** 会议室数据访问边界；写操作在同一个锁内完成读改写。 */
public interface MeetingRoomRepository {

    /** 例：read() 返回不可变快照，查询逻辑只读使用。 */
    MeetingRoomData read();

    /** 例：update(data -> ...) 原子地校验并写回，失败则不落盘。 */
    <T> T update(Function<MeetingRoomData, Update<T>> updater);

    record Update<T>(MeetingRoomData data, T result) {

        public static <T> Update<T> unchanged(MeetingRoomData data, T result) {
            return new Update<>(data, result);
        }

        public static <T> Update<T> changed(MeetingRoomData data, T result) {
            return new Update<>(data, result);
        }
    }
}
