package com.dzc.knowledge.description;

import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
public final class Metadata {
    private Metadata() {}

    public static String clean(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        List<String> values = new ArrayList<>();
        try {
            JsonNode node = JsonMapper.shared().readTree(raw);
            node.properties().forEach(entry -> {
                JsonNode value = entry.getValue();
                if (value.isString() || value.isBoolean()) {
                    String text = value.asString().strip();
                    if (!text.isEmpty() && !text.matches("(?is).*(\\d|https?:|www\\.|://|\\.com|\\.cn).*")) {
                        values.add(String.join("：", entry.getKey(), text));
                    }
                }
            });
        } catch (RuntimeException ex) {
            log.warn("忽略无效 metadata");
        }
        return String.join("，", values);
    }
}
