package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import com.dzc.meetingroom.service.MeetingRoomService;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.validation.beanvalidation.MethodValidationInterceptor;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 工具与评测集共用的测试数据。真实 SQL 和事务由 WebAgent 的 PostgreSQL 集成测试覆盖。 */
public class MeetingRoomFixture {

    private static final MethodValidationInterceptor VALIDATION = new MethodValidationInterceptor();

    public final MeetingRoomMapper roomMapper = mock(MeetingRoomMapper.class);
    public final BookingMapper bookingMapper = mock(BookingMapper.class);
    public final List<Booking> bookings;

    public MeetingRoomFixture() {
        this(defaultRooms(), List.of());
    }

    public MeetingRoomFixture(List<MeetingRoom> rooms, List<Booking> initialBookings) {
        bookings = new ArrayList<>(initialBookings);
        when(roomMapper.lockById(anyString())).thenAnswer(call -> rooms.stream()
                .filter(room -> room.getId().equals(call.getArgument(0))).findFirst().orElse(null));
        when(roomMapper.selectOneById(anyString())).thenAnswer(call -> roomMapper.lockById(call.getArgument(0)));
        when(roomMapper.findAvailable(any(), anyInt())).thenAnswer(call -> rooms.stream()
                .filter(room -> room.getActive() && room.getCapacity() >= call.<Integer>getArgument(1))
                .filter(room -> overlaps(room.getId(), call.getArgument(0)).isEmpty())
                .sorted(Comparator.comparingInt(MeetingRoom::getCapacity).thenComparing(MeetingRoom::getRoomNumber))
                .toList());
        when(bookingMapper.findOverlapping(anyString(), any())).thenAnswer(call ->
                overlaps(call.getArgument(0), call.getArgument(1)));
        when(bookingMapper.lockById(anyString())).thenAnswer(call -> bookings.stream()
                .filter(booking -> booking.getId().equals(call.getArgument(0))).findFirst().orElse(null));
        when(bookingMapper.insert(any(Booking.class))).thenAnswer(call -> {
            bookings.add(call.getArgument(0));
            return 1;
        });
    }

    public MeetingRoomService service(Clock clock) {
        // 单元测试不启动 Spring Boot，显式启用和生产环境一致的方法校验。
        ProxyFactory factory = new ProxyFactory(new MeetingRoomService(roomMapper, bookingMapper, clock));
        factory.addAdvice(VALIDATION);
        return (MeetingRoomService) factory.getProxy();
    }

    static List<MeetingRoom> defaultRooms() {
        return List.of(
                new MeetingRoom("room-101", "101", 4, true),
                new MeetingRoom("room-201", "201", 6, true),
                new MeetingRoom("room-202", "202", 8, true),
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-501", "501", 12, true));
    }

    private List<Booking> overlaps(String roomId, TimeSlot slot) {
        return bookings.stream()
                .filter(booking -> booking.getStatus() == BookingStatus.ACTIVE)
                .filter(booking -> booking.getRoomId().equals(roomId))
                .filter(booking -> booking.getBookingDate().equals(slot.date()))
                .filter(booking -> booking.getStartTime().isBefore(slot.endTime()))
                .filter(booking -> booking.getEndTime().isAfter(slot.startTime()))
                .toList();
    }
}
