package com.dzc.knowledge.server;

import java.util.List;

public record Answer(String answer, List<Long> sources, List<Long> candidates) {
    public static Answer message(String text) {
        return new Answer(text, List.of(), List.of());
    }
}
