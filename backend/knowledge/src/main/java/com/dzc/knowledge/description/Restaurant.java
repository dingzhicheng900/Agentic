package com.dzc.knowledge.description;

import java.math.BigDecimal;
import java.util.List;

public record Restaurant(long id, String name, String brand, String brandDescription, String brandMetadata,
        String cuisine, String status, String description, String metadata, String address,
        BigDecimal price, Integer seats, BigDecimal area, String opened, String district, Integer metro,
        Double longitude, Double latitude, List<Facility> facilities, List<Dish> dishes, List<Hours> hours,
        BigDecimal rating, long reviews, List<Comment> comments) {
    public record Facility(String code, String name, String note) {}
    public record Dish(String name, String category, BigDecimal price, boolean signature, Integer spicy,
                       String description) {}
    public record Hours(int day, String start, String end, boolean closed) {}
    public record Comment(long id, String text, String date) {}

    public String note(String code) {
        return facilities.stream().filter(f -> code.equals(f.code()) && f.note() != null)
                .map(Facility::note).findFirst().orElse("");
    }

    public boolean has(String code) {
        return facilities.stream().anyMatch(f -> code.equals(f.code()));
    }
}
