package com.dzc.knowledge.server;

import com.dzc.knowledge.server.QueryPlan.Filters;
import com.dzc.knowledge.server.QueryPlan.Sort;
import com.dzc.knowledge.server.QueryPlan.Task;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 只有这里定义的常量可以成为 SQL 片段，所有外部值一律绑定。 */
record SqlPlan(String sql, String diagnostics, Map<String, Object> params, List<String> keys) {
    static final int CAP = 500;
    private static final String FROM = """
             FROM public.restaurant r JOIN public.brand b ON b.id=r.brand_id
             LEFT JOIN public.restaurant_location l ON l.id=r.id
             LEFT JOIN public.restaurant_spec s ON s.id=r.id
            """;
    private static final String POINT = "ST_SetSRID(ST_MakePoint(:longitude,:latitude),4326)::geography";

    static SqlPlan compile(QueryPlan plan) {
        Filters f = plan.filters();
        Map<String, Object> args = new LinkedHashMap<>();
        Map<String, String> checks = new LinkedHashMap<>();
        String base = FROM + " WHERE r.is_deleted=false";
        if (f.task() != Task.DETAIL) {
            base += " AND r.status='营业中'";
        }
        if (f.id() != null) {
            base += " AND r.id=:id";
            args.put("id", f.id());
        }
        if (f.name() != null) {
            base += " AND r.name=:name";
            args.put("name", f.name());
        }
        if (f.brand() != null) {
            base += " AND b.name=:brand";
            args.put("brand", f.brand());
        }
        if (!f.cuisines().isEmpty()) {
            checks.put("菜系", "r.cuisine IN (:cuisines)");
            args.put("cuisines", f.cuisines());
        }
        if (f.district() != null) {
            checks.put("商圈", "l.district=:district");
            args.put("district", f.district());
        }
        if (f.maxPrice() != null) {
            checks.put("人均上限", "nullif(s.avg_price,0)<=:maxPrice");
            args.put("maxPrice", f.maxPrice());
        }
        if (f.minPrice() != null) {
            checks.put("人均下限", "nullif(s.avg_price,0)>=:minPrice");
            args.put("minPrice", f.minPrice());
        }
        if (f.sort() == Sort.PRICE && f.minPrice() == null && f.maxPrice() == null) {
            checks.put("人均", "nullif(s.avg_price,0) IS NOT NULL");
        }
        if (f.people() != null) {
            checks.put("全店座位", "(s.seat_count IS NULL OR s.seat_count>=:people)");
            args.put("people", f.people());
        }
        if (f.minSeats() != null) {
            checks.put("座位数", "s.seat_count>=:seats");
            args.put("seats", f.minSeats());
        }
        if (f.minArea() != null) {
            checks.put("面积", "s.floor_area_m2>=:area");
            args.put("area", f.minArea());
        }
        if (f.openedAfter() != null) {
            checks.put("开业日期", "s.opened_at>=:opened");
            args.put("opened", f.openedAfter());
        }
        if (f.maxMetro() != null) {
            checks.put("地铁距离", "l.metro_distance_m<=:metro");
            args.put("metro", f.maxMetro());
        }
        String distance = "NULL::float8";
        if (f.longitude() != null) {
            args.put("longitude", f.longitude());
            args.put("latitude", f.latitude());
            distance = "ST_Distance(l.location," + POINT + ")";
            if (f.radiusMeters() != null) {
                checks.put("直线距离", "ST_DWithin(l.location," + POINT + ",:radius)");
                args.put("radius", f.radiusMeters());
            } else if (f.sort() == Sort.DISTANCE) {
                checks.put("直线距离", "l.location IS NOT NULL");
            }
        }
        if (plan.moment() != null) {
            checks.put("时段", "public.regular_open(r.id,:day,:moment)");
            args.put("day", plan.weekday());
            args.put("moment", plan.moment());
        }
        String reviews = " FROM public.review v WHERE v.restaurant_id=r.id";
        if (f.reviewSince() != null) {
            reviews += " AND v.created_at>=:since";
            args.put("since", f.reviewSince().atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toOffsetDateTime());
        }
        String rating = "(SELECT avg(v.rating)" + reviews + ")";
        if (f.minRating() != null) {
            checks.put("评分", rating + ">=:rating");
            args.put("rating", f.minRating());
        } else if (f.sort() == Sort.RATING || f.reviewSince() != null) {
            checks.put("评分", rating + " IS NOT NULL");
        }
        List<String> dish = new ArrayList<>();
        if (f.dish() != null) {
            dish.add("d.name=:dish");
            args.put("dish", f.dish());
        }
        if (Boolean.TRUE.equals(f.signature())) {
            dish.add("d.is_signature");
        }
        if (f.spicy() != null) {
            dish.add("d.spicy_level=:spicy");
            args.put("spicy", f.spicy());
        }
        if (f.maxDishPrice() != null) {
            dish.add("d.price<=:dishPrice");
            args.put("dishPrice", f.maxDishPrice());
        }
        if (!dish.isEmpty()) {
            checks.put("菜品", "EXISTS (SELECT 1 FROM public.dish d WHERE d.restaurant_id=r.id AND "
                    + String.join(" AND ", dish) + ")");
        }
        String facility = "EXISTS (SELECT 1 FROM public.restaurant_facility f WHERE f.restaurant_id=r.id AND ";
        if (Boolean.TRUE.equals(f.anyFacility()) && !f.facilities().isEmpty()) {
            checks.put("任选设施", facility + "f.facility_code IN (:facilities))");
            args.put("facilities", f.facilities());
        } else {
            for (String code : f.facilities()) {
                checks.put(code, facility + "f.facility_code=:" + code + ")");
                args.put(code, code);
            }
        }
        String tail = " ORDER BY r.id LIMIT 501";
        String where = checks.values().stream().map(s -> " AND (" + s + ")").collect(Collectors.joining());
        String flags = checks.values().stream().map(s -> ", (" + s + ")").collect(Collectors.joining());
        String select = "SELECT r.id AS id, " + distance + ", " + rating + ", (SELECT count(*)" + reviews + ")";
        return new SqlPlan(select + base + where + tail, select + flags + base + tail, args,
                List.copyOf(checks.keySet()));
    }

    void verify(String supplied) {
        if (!sql.equals(supplied) || !supplied.startsWith("SELECT ") || supplied.contains(";")) {
            throw new IllegalArgumentException("拒绝非本轮只读计划，请重新提问");
        }
    }
}
