package com.dzc.meetingroom;

import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.repository.MeetingRoomRepository;

import java.util.function.Function;

/** 单测用的内存仓库，保持与 JSON 仓库相同的原子更新语义。 */
final class InMemoryMeetingRoomRepository implements MeetingRoomRepository {

    private MeetingRoomData data;

    InMemoryMeetingRoomRepository(MeetingRoomData data) {
        this.data = data;
    }

    @Override
    public synchronized MeetingRoomData read() {
        return data;
    }

    @Override
    public synchronized <T> T update(Function<MeetingRoomData, Update<T>> updater) {
        Update<T> update = updater.apply(data);
        data = update.data();
        return update.result();
    }
}
