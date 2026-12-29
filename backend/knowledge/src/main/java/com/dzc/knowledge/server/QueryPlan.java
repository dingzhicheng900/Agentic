package com.dzc.knowledge.server;

import com.dzc.knowledge.description.SpatialService.Point;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

public record QueryPlan(String question, Filters filters, LocalDateTime asOf, String clarify) {
    public enum Task { SEARCH, RANK, COUNT, DETAIL }
    public enum Sort { DEFAULT, RATING, PRICE, DISTANCE }

    public record Filters(Task task, Sort sort, Integer limit, Long id, String name, String brand,
            List<String> cuisines, String district, Integer radiusMeters, Double longitude, Double latitude,
            BigDecimal maxPrice, BigDecimal minPrice, BigDecimal totalBudget, Integer people,
            Integer minSeats, BigDecimal minArea, LocalDate openedAfter, Integer maxMetro,
            List<String> facilities, Boolean anyFacility, String dish, Boolean signature,
            BigDecimal maxDishPrice, Integer spicy, Integer day, LocalTime time, Boolean now,
            BigDecimal minRating, LocalDate reviewSince, String vector_query) {
        public Filters {
            task = task == null ? Task.SEARCH : task;
            sort = sort == null ? (task == Task.RANK ? Sort.RATING : Sort.DEFAULT) : sort;
            limit = limit == null ? 3 : limit;
            cuisines = cuisines == null ? List.of() : List.copyOf(cuisines);
            facilities = facilities == null ? List.of() : List.copyOf(facilities);
            if (!Set.of("private_room", "parking", "wifi", "accessible", "takeout", "pet_friendly")
                    .containsAll(facilities) || limit < 1 || limit > 500 || day != null && (day < 1 || day > 7)
                    || people != null && people < 1 || radiusMeters != null && radiusMeters < 0
                    || (longitude == null) != (latitude == null)) {
                throw new IllegalArgumentException("条件不完整或超出范围，请核实后重试");
            }
            if (longitude != null) {
                new Point(longitude, latitude);
            }
        }

        public boolean requiresRoom() {
            return facilities.contains("private_room") && (!Boolean.TRUE.equals(anyFacility) || facilities.size() == 1);
        }
    }

    public int weekday() {
        return filters.day() == null ? asOf.getDayOfWeek().getValue() : filters.day();
    }

    public LocalTime moment() {
        return Boolean.TRUE.equals(filters.now()) ? asOf.toLocalTime() : filters.time();
    }

    public String vector_query() {
        return filters.vector_query();
    }

    public String sql() {
        return clarify == null ? SqlPlan.compile(this).sql() : null;
    }
}
