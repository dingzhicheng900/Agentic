package com.dzc.knowledge.template;

import java.util.HashMap;
import java.util.Map;
import org.springframework.util.PropertyPlaceholderHelper;

public final class Text {
    private static final PropertyPlaceholderHelper HELPER = new PropertyPlaceholderHelper("${", "}");

    private Text() {}

    public static String render(String template, Object... pairs) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            String text = value == null ? "" : value.toString();
            values.put(pairs[i].toString(), text.isBlank() ? "未提供" : text.replace("${", "＄{"));
        }
        return HELPER.replacePlaceholders(template, values::get).strip();
    }
}
