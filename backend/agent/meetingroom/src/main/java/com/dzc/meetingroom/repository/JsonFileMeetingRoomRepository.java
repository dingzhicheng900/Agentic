package com.dzc.meetingroom.repository;

import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.model.Booking;
import com.dzc.meetingroom.model.MeetingRoom;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 单 JVM 的 JSON mock 存储：内存快照 + 锁 + 同目录临时文件原子替换。
 * 多实例同时写同一文件不在本期支持范围内。
 */
public class JsonFileMeetingRoomRepository implements MeetingRoomRepository {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final int SUPPORTED_VERSION = 1;

    private final Path file;
    private final Object lock = new Object();

    /** 例：new JsonFileMeetingRoomRepository(dataDir.resolve("meeting-rooms-mock.json"))。 */
    public JsonFileMeetingRoomRepository(Path file) {
        this.file = file;
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file)) {
                load();
            } else {
                writeAtomically(MeetingRoomData.initialData());
            }
        } catch (IOException e) {
            throw new IllegalStateException("初始化会议室 mock 文件失败：" + file, e);
        }
    }

    @Override
    public MeetingRoomData read() {
        synchronized (lock) {
            try {
                return load();
            } catch (IOException e) {
                throw sourceFailure("读取会议室 mock 文件失败", e);
            }
        }
    }

    @Override
    public <T> T update(Function<MeetingRoomData, Update<T>> updater) {
        synchronized (lock) {
            try {
                MeetingRoomData current = load();
                Update<T> update = updater.apply(current);
                if (update.data() != current) {
                    writeAtomically(update.data());
                }
                return update.result();
            } catch (IOException e) {
                throw sourceFailure("写入会议室 mock 文件失败", e);
            }
        }
    }

    /** 例：load() 发现版本或数据结构非法时保留原文件并报错。 */
    private MeetingRoomData load() throws IOException {
        String json = Files.readString(file);
        MeetingRoomData data;
        try {
            data = JSON_MAPPER.readValue(json, MeetingRoomData.class);
        } catch (RuntimeException e) {
            throw new IOException("mock 文件不是合法 JSON", e);
        }
        validate(data);
        return data;
    }

    private void validate(MeetingRoomData data) throws IOException {
        if (data == null || data.version() != SUPPORTED_VERSION || data.rooms() == null || data.bookings() == null) {
            throw new IOException("mock 文件版本或结构不正确");
        }
        Set<String> roomIds = new HashSet<>();
        Set<String> roomNumbers = new HashSet<>();
        for (MeetingRoom room : data.rooms()) {
            if (room == null || room.id() == null || room.roomNumber() == null || room.capacity() <= 0
                    || !roomIds.add(room.id()) || !roomNumbers.add(room.roomNumber())) {
                throw new IOException("mock 文件包含非法或重复房间");
            }
        }
        Set<String> bookingIds = new HashSet<>();
        Set<OperationKey> operationKeys = new HashSet<>();
        List<Booking> bookings = data.bookings();
        for (int i = 0; i < bookings.size(); i++) {
            Booking booking = bookings.get(i);
            if (booking == null || booking.id() == null || booking.userId() == null || booking.roomId() == null
                    || booking.date() == null || booking.startTime() == null || booking.endTime() == null
                    || booking.status() == null || booking.createdAt() == null || booking.updatedAt() == null
                    || booking.attendees() <= 0 || !booking.endTime().isAfter(booking.startTime())
                    || !roomIds.contains(booking.roomId()) || !bookingIds.add(booking.id())) {
                throw new IOException("mock 文件包含非法预订");
            }
            if (booking.operationId() != null
                    && (booking.operationId().isBlank()
                    || !operationKeys.add(new OperationKey(booking.userId(), booking.operationId())))) {
                throw new IOException("mock 文件包含重复或非法的幂等标识");
            }
            for (int j = 0; j < i; j++) {
                Booking previous = bookings.get(j);
                if (booking.status() == BookingStatus.ACTIVE && previous.status() == BookingStatus.ACTIVE
                        && overlaps(booking, previous)) {
                    throw new IOException("mock 文件包含重叠的有效预订");
                }
            }
        }
    }

    private record OperationKey(String userId, String operationId) {
    }

    private static boolean overlaps(Booking first, Booking second) {
        return first.roomId().equals(second.roomId()) && first.date().equals(second.date())
                && first.startTime().isBefore(second.endTime()) && first.endTime().isAfter(second.startTime());
    }

    /** 例：writeAtomically(data) 先写同目录临时文件，再替换正式文件。 */
    private void writeAtomically(MeetingRoomData data) throws IOException {
        Path parent = file.getParent();
        Path temp = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temp, JSON_MAPPER.writeValueAsString(data));
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private MeetingRoomException sourceFailure(String message, IOException cause) {
        return new MeetingRoomException(MeetingRoomStatus.SOURCE_FAILURE, message + "：" + cause.getMessage());
    }
}
