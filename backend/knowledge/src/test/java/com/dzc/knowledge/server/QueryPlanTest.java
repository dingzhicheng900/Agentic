package com.dzc.knowledge.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dzc.knowledge.description.Metadata;
import com.dzc.knowledge.description.SpatialService;
import com.dzc.knowledge.server.BusinessQuery.Candidate;
import com.dzc.knowledge.server.BusinessQuery.Row;
import com.dzc.knowledge.server.RestaurantSearch.Ranked;
import com.dzc.knowledge.template.Text;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QueryPlanTest {
    private static final LocalDateTime FRIDAY = LocalDateTime.parse("2026-12-25T19:00");

    private QueryPlan plan(String json) {
        return QueryPlanner.decode("选店", json, null, FRIDAY);
    }

    @Test
    void metadataAndTemplates() {
        assertThat(Metadata.clean("""
                {"露台":true,"备注":"  亲子  ","年份":2026,"地址":"121，31","网址":"https://example.org",
                 "时间":"10:00","空白":"  ","空":null}
                """)).isEqualTo("露台：true，备注：亲子");
        assertThat(Metadata.clean("bad")).isEmpty();
        assertThat(Text.render("「${name}」${value}", "name", "甲", "value", null)).isEqualTo("「甲」未提供");
    }

    @Test
    void coordinates() {
        assertThat(SpatialService.parse("东街 121.47，31.23")).isEqualTo(new SpatialService.Point(121.47, 31.23));
        assertThat(SpatialService.parse("218,90", "181,10", "-190,10", "120,-91")).isNull();
    }

    @Test
    void groupingAndPatching() {
        QueryPlan initial = plan("""
                {"cuisines":["川菜","火锅"],"facilities":["private_room","parking"],"radiusMeters":3000}
                """);
        assertThat(initial.clarify()).contains("起点");
        QueryPlan changed = QueryPlanner.decode("(121.47, 31.23)", "{\"maxPrice\":120}", initial.filters(), FRIDAY);
        assertThat(changed.sql()).contains("ST_DWithin", "r.cuisine IN (:cuisines)", "=:private_room", "=:parking")
                .doesNotContain("121.47");
        assertThat(changed.sql().split("EXISTS")).hasSize(3);
        assertThat(QueryPlanner.decode("任选", "{\"anyFacility\":true}", changed.filters(), FRIDAY).sql())
                .contains("facility_code IN (:facilities)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "bad", "{\"sql\":\"DELETE FROM restaurant\"}",
            "{\"unknown\":true}", "{\"day\":8}", "{\"facilities\":[\"x;delete\"]}", "{} {}"})
    void rejectsInvalidPlans(String raw) {
        assertThatThrownBy(() -> plan(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fencedJsonAndExactSqlAllowList() {
        QueryPlan p = plan("\u0060\u0060\u0060json\n{\"brand\":\"O'Reilly\",\"now\":true}\n\u0060\u0060\u0060");
        assertThat(p.weekday()).isEqualTo(5);
        assertThat(p.moment().getHour()).isEqualTo(19);
        SqlPlan sql = SqlPlan.compile(p);
        assertThat(sql.sql()).doesNotContain("Reilly");
        sql.verify(p.sql());
        assertThatThrownBy(() -> sql.verify(p.sql() + ";DELETE FROM review")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryPlanner.decode("要包间", "{\"vector_query\":\"安静\"}", null, FRIDAY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectInventedOriginsAndLostLimits() {
        assertThatThrownBy(() -> QueryPlanner.decode("离我3公里内", """
                {"longitude":121.47,"latitude":31.23,"radiusMeters":3000}
                """, null, FRIDAY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueryPlanner.decode("六个人", "{\"people\":4}", null, FRIDAY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ratingUsesUnroundedAverageThenSampleSize() {
        Ranked a = ranked("4.499", 100);
        Ranked b = ranked("4.500", 10);
        Ranked c = ranked("4.500", 20);
        assertThat(List.of(a, b, c).stream().sorted(RestaurantSearch.order(QueryPlan.Sort.RATING))).containsExactly(c, b, a);
        assertThat(RoomPolicy.number("四")).isEqualTo(4);
        assertThat(RoomPolicy.number("十二")).isEqualTo(12);
    }

    private Ranked ranked(String rating, int samples) {
        Row row = new Row(1, null, new BigDecimal(rating), samples, List.of());
        return new Ranked(new Candidate(null, row, List.of()), null, 0);
    }
}
