package com.dzc.meetingroom.template;

import org.springframework.util.PropertyPlaceholderHelper;

import java.util.Map;

public final class BookingTemplate {

    private static final PropertyPlaceholderHelper PLACEHOLDERS = new PropertyPlaceholderHelper("${", "}");
    private static final String INSUFFICIENT_CAPACITY = """
            房间 ${roomNumber} 最多可坐 ${capacity} 人，不满足人数要求""";

    private BookingTemplate() {
    }

    public static String insufficientCapacity(String roomNumber, int capacity) {
        Map<String, String> values = Map.of("roomNumber", roomNumber, "capacity", Integer.toString(capacity));
        return PLACEHOLDERS.replacePlaceholders(INSUFFICIENT_CAPACITY, values::get);
    }
}
