package com.dzc.knowledge.server;

import com.dzc.knowledge.description.Restaurant;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public record Evidence(int polarity, String source, String quote) {
    private static final Pattern TALK = Pattern.compile("聊天|安静|说话|交谈|聊事情|谈事|谈话|交心|清静|安宁");
    private static final Pattern NEGATIVE = Pattern.compile("提高嗓门|大声喊|听不清|不安静|不适合|吵闹|嘈杂|太吵|隔壁唱歌");
    private static final Pattern POSITIVE = Pattern.compile("安静|清静|安宁|听得清|适合聊天|方便交谈|不吵|轻松说话");
    private static final Evidence NONE = new Evidence(0, "", "");

    public static Evidence find(Restaurant shop, String preference) {
        if (preference == null || preference.isBlank()) {
            return NONE;
        }
        Stream<Evidence> reviews = shop.comments().stream().map(c -> match("顾客评价", c.text(), preference));
        return Stream.concat(reviews, Stream.of(match("门店介绍", shop.description(), preference)))
                .filter(Objects::nonNull).findFirst().orElse(NONE);
    }

    private static Evidence match(String source, String text, String preference) {
        if (text == null) {
            return null;
        }
        boolean talk = TALK.matcher(preference).find();
        boolean related = talk ? NEGATIVE.matcher(text).find() || POSITIVE.matcher(text).find()
                : text.contains(preference);
        if (!related) {
            return null;
        }
        boolean negative = talk ? NEGATIVE.matcher(text).find() : text.contains("不" + preference);
        return new Evidence(negative ? -1 : 1, source, text);
    }
}
