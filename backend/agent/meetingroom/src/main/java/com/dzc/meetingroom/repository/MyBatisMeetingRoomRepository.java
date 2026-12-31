package com.dzc.meetingroom.repository;

import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 会议室数据的 PostgreSQL 实现（MyBatis-Flex）。
 * 写操作在事务内先锁住全部房间行，再读快照执行回调；回调返回 changed 时按预订 id 差量落库。
 */
public class MyBatisMeetingRoomRepository implements MeetingRoomRepository {

    private final MeetingRoomMapper roomMapper;
    private final BookingMapper bookingMapper;
    private final TransactionTemplate transactionTemplate;

    public MyBatisMeetingRoomRepository(MeetingRoomMapper roomMapper,
                                        BookingMapper bookingMapper,
                                        TransactionTemplate transactionTemplate) {
        this.roomMapper = roomMapper;
        this.bookingMapper = bookingMapper;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public MeetingRoomData read() {
        return new MeetingRoomData(roomMapper.listAll(), bookingMapper.listAll());
    }

    @Override
    public <T> T update(Function<MeetingRoomData, Update<T>> updater) {
        return transactionTemplate.execute(status -> {
            MeetingRoomData current = new MeetingRoomData(roomMapper.lockAll(), bookingMapper.listAll());
            Update<T> update = updater.apply(current);
            if (update.data() != current) {
                saveBookings(current.bookings(), update.data().bookings());
            }
            return update.result();
        });
    }

    /** 预订只增不删；按 id 对比新旧快照，新增 INSERT，内容变化的 UPDATE。 */
    private void saveBookings(List<Booking> previous, List<Booking> updated) {
        Map<String, Booking> previousById = new HashMap<>();
        for (Booking booking : previous) {
            previousById.put(booking.getId(), booking);
        }
        Set<String> keptIds = new HashSet<>();
        for (Booking booking : updated) {
            keptIds.add(booking.getId());
            Booking old = previousById.get(booking.getId());
            if (old == null) {
                bookingMapper.insert(booking);
            } else if (!old.equals(booking)) {
                bookingMapper.update(booking);
            }
        }
        for (Booking booking : previous) {
            if (!keptIds.contains(booking.getId())) {
                bookingMapper.deleteById(booking.getId());
            }
        }
    }
}
