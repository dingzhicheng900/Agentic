package com.dzc.knowledge.template;

import com.dzc.knowledge.description.Metadata;
import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.Restaurant.Comment;
import com.dzc.knowledge.description.Restaurant.Facility;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class DescriptionTemplate {
    private static final String SHOP = """
            ${brand} · ${name}（${cuisine}，${status}）
            ${info}
            """;

    private DescriptionTemplate() {}

    public static String render(Restaurant r) {
        String dishes = r.dishes().stream().map(d -> join(d.signature() ? "招牌菜" : d.category(),
                d.name(), d.description())).collect(Collectors.joining("；"));
        String notes = r.comments().stream().map(Comment::text).distinct().limit(10)
                .collect(Collectors.joining("；"));
        String info = join(r.brandDescription(), Metadata.clean(r.brandMetadata()), r.description(),
                Metadata.clean(r.metadata()), r.facilities().stream().map(Facility::name)
                        .collect(Collectors.joining("、")), dishes, notes);
        return Text.render(SHOP, "brand", r.brand(), "name", r.name(), "cuisine", r.cuisine(),
                "status", r.status(), "info", info).replace("未提供", "");
    }

    private static String join(String... parts) {
        return Stream.of(parts).filter(Objects::nonNull).filter(s -> !s.isBlank())
                .collect(Collectors.joining("，"));
    }
}
