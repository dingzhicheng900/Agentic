package com.dzc.knowledge.description;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class SpatialService {
    private static final Pattern PAIR = Pattern.compile(
            "(?<![\\d.\\-+])([-+]?\\d+(?:\\.\\d+)?)\\s*[,，]\\s*([-+]?\\d+(?:\\.\\d+)?)(?![\\d.])");
    private final JdbcTemplate jdbc;
    private final String upsert;

    public SpatialService(JdbcTemplate jdbc) throws IOException {
        this.jdbc = jdbc;
        upsert = new ClassPathResource("sql/location.sql").getContentAsString(StandardCharsets.UTF_8);
    }

    public record Point(double longitude, double latitude) {
        public Point {
            if (!(Math.abs(longitude) <= 180 && Math.abs(latitude) <= 90)) {
                throw new IllegalArgumentException("起点经纬度超出范围");
            }
        }
    }

    public static Point parse(String... fields) {
        for (String field : fields) {
            if (field == null) {
                continue;
            }
            Matcher matcher = PAIR.matcher(field);
            while (matcher.find()) {
                double x = Double.parseDouble(matcher.group(1));
                double y = Double.parseDouble(matcher.group(2));
                if (Math.abs(x) <= 180 && Math.abs(y) <= 90) {
                    return new Point(x, y);
                }
            }
        }
        return null;
    }

    public int fill() {
        return jdbc.query("""
                SELECT r.id,r.address,r.metadata,l.longitude,l.latitude FROM public.restaurant r
                LEFT JOIN public.restaurant_location l ON l.id=r.id WHERE NOT r.is_deleted AND l.location IS NULL
                """, (rs, row) -> {
            long id = rs.getLong(1);
            Point p = rs.getObject(4) == null ? parse(rs.getString(2), rs.getString(3))
                    : new Point(rs.getDouble(4), rs.getDouble(5));
            if (p == null) {
                log.warn("坐标无法解析 restaurantId={}", id);
                return 0;
            }
            return jdbc.update(upsert, id, p.longitude(), p.latitude(), p.longitude(), p.latitude());
        }).stream().mapToInt(Integer::intValue).sum();
    }
}
