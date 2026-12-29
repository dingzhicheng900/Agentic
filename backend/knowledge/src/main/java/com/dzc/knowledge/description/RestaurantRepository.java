package com.dzc.knowledge.description;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class RestaurantRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final String sql;

    public RestaurantRepository(NamedParameterJdbcTemplate jdbc) throws IOException {
        this.jdbc = jdbc;
        sql = new ClassPathResource("sql/details.sql").getContentAsString(StandardCharsets.UTF_8);
    }

    public List<Restaurant> page(String cuisine, long after) {
        List<Long> ids = jdbc.queryForList("""
                SELECT id FROM public.restaurant WHERE NOT is_deleted AND cuisine=:cuisine AND id>:after
                ORDER BY id LIMIT 8
                """, Map.of("cuisine", cuisine, "after", after), Long.class);
        return details(ids);
    }

    public List<Restaurant> details(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, Restaurant> found = new LinkedHashMap<>();
        jdbc.query(sql, Map.of("ids", ids), rs -> {
            Restaurant shop = JsonMapper.shared().readValue(rs.getString(1), Restaurant.class);
            found.put(shop.id(), shop);
        });
        return ids.stream().distinct().map(found::get).filter(Objects::nonNull).toList();
    }
}
