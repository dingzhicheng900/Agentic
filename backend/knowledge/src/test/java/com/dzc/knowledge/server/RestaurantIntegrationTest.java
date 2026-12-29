package com.dzc.knowledge.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.RestaurantRepository;
import com.dzc.knowledge.description.SpatialService;
import com.dzc.knowledge.operate.vector.RestaurantIndex;
import com.dzc.knowledge.template.DescriptionTemplate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {"spring.ai.openai.api-key=offline", "spring.config.import=optional:classpath:/none.yml"})
@EnabledIfEnvironmentVariable(named = "KNOWLEDGE_IT", matches = "true")
@Transactional
class RestaurantIntegrationTest {
    private static final String BASE = """
            {"cuisines":["粤菜"],"district":"人民广场","day":5,"time":"19:00","people":6,"maxPrice":100,
             "facilities":["private_room","parking"],"vector_query":"安静"}
            """;
    private static final LocalDateTime FRIDAY = LocalDateTime.parse("2026-12-25T19:00");

    @Autowired RestaurantSearch search;
    @Autowired RestaurantRepository repository;
    @Autowired JdbcTemplate jdbc;
    @Autowired SpatialService spatial;
    @MockitoBean RestaurantIndex index;

    @BeforeEach
    void reset() {
        when(index.search(any(), any())).thenReturn(new RestaurantIndex.Matches(Map.of(103L, 1.0), false));
    }

    private Answer run(String body) {
        QueryPlan plan = QueryPlanner.decode("查店", body, null, FRIDAY);
        return search.search(plan, plan.sql());
    }

    @Test
    void t01t05FacilitiesAndDetails() {
        Answer first = run(BASE);
        assertThat(first.sources()).containsExactly(101L);
        assertThat(first.answer()).contains("92 元", "17:00～21:30", "停车", "500 元", "6 人", "包间安静");
        assertThat(run(BASE.replace("{", "{\"anyFacility\":true,")).candidates()).containsExactly(101L, 102L, 104L);
        List<Restaurant> shops = repository.details(List.of(103L, 101L, 103L, 146L, 145L));
        assertThat(shops).extracting(Restaurant::id).containsExactly(103L, 101L, 145L);
        assertThat(DescriptionTemplate.render(shops.get(1))).contains("白切鸡", "包间安静")
                .doesNotContain("500 元", "参考人均", "121.47", "4.30");
    }

    @Test
    void t02t03Boundaries() {
        assertThat(run("""
                {"cuisines":["川菜"],"maxPrice":100,"minRating":4.5}
                """).candidates()).containsExactly(107L);
        jdbc.update("""
                UPDATE restaurant_location SET location=ST_Project(
                  ST_SetSRID(ST_MakePoint(121.47,31.23),4326)::geography,
                  CASE id WHEN 107 THEN 3000 ELSE 3001 END,0) WHERE id IN (107,105)
                """);
        QueryPlan nearby = QueryPlanner.decode("离我3公里内的川菜或火锅，起点 (121.47,31.23)", """
                {"cuisines":["川菜","火锅"],"radiusMeters":3000,"longitude":121.47,"latitude":31.23}
                """, null, FRIDAY);
        assertThat(search.search(nearby, nearby.sql()).candidates()).contains(107L, 120L).doesNotContain(105L, 112L, 101L);
    }

    @Test
    void t04t13EvidenceCannotOverrideBudget() {
        jdbc.update("UPDATE review SET content=null WHERE restaurant_id=101");
        jdbc.update("UPDATE review SET content='平常说话的音量就听得清' WHERE restaurant_id=103");
        Answer single = run(BASE);
        assertThat(single.sources()).containsExactly(101L);
        assertThat(single.answer()).contains("未知");
        jdbc.update("UPDATE review SET content='隔壁唱歌，得提高嗓门' WHERE restaurant_id=101");
        String both = BASE.replace("100", "120").replace("安静", "方便聊事情");
        assertThat(run(both.replace("\"方便聊事情\"", "null")).sources()).containsExactly(101L, 103L);
        Answer preferred = run(both);
        assertThat(preferred.candidates()).containsExactly(101L, 103L);
        assertThat(preferred.sources()).containsExactly(103L, 101L);
        assertThat(preferred.answer()).contains("提高嗓门", "听得清");
    }

    @Test
    void t06t07SeparateBranches() {
        assertThat(run("""
                {"task":"DETAIL","brand":"海底捞"}
                """).sources()).containsExactly(105L, 106L);
        assertThat(search.detail(105, null).answer()).contains("毛肚", "17:00").doesNotContain("虾滑", "23:00");
        assertThat(search.detail(101, null).answer()).contains("停车收费", "暂无实时", "容量", "儿童游乐区", "500 元");
    }

    @Test
    void t08e02ScheduleAndCount() {
        assertThat(open(147, 6, "01:00")).isTrue();
        assertThat(open(147, 6, "02:00")).isFalse();
        assertThat(open(148, 5, "15:00")).isFalse();
        assertThat(open(148, 5, "17:00")).isTrue();
        assertThat(open(119, 5, "19:00")).isNull();
        jdbc.update("INSERT INTO business_hour(restaurant_id,day_of_week,is_closed) VALUES(148,5,true)");
        assertThat(open(148, 5, "19:00")).isNull();
        assertThat(run("""
                {"task":"COUNT","now":true,"cuisines":["川菜"]}
                """).answer()).contains("预计 12 家营业", "1 家时段未知");
    }

    private Boolean open(long shop, int day, String time) {
        return jdbc.queryForObject("SELECT public.regular_open(?,?,?::time)", Boolean.class, shop, day, time);
    }

    @Test
    void t09t11SingleConstraintConflicts() {
        assertThat(run(BASE.replace("{", "{\"totalBudget\":450,")).answer()).contains("500 元", "450 元");
        jdbc.update("UPDATE restaurant_facility SET extra_info='最大包间坐四人' WHERE restaurant_id=101 AND facility_code='private_room'");
        Answer small = run(BASE);
        assertThat(small.sources()).isEmpty();
        assertThat(small.answer()).contains("坐不下 6 人");
        assertThat(run("""
                {"id":103,"maxPrice":100}
                """).answer()).contains("超出上限 10 元");
    }

    @Test
    void t12StaleIndexAndDetail() {
        QueryPlan plan = QueryPlanner.decode("选店", BASE, null, FRIDAY);
        jdbc.update("UPDATE restaurant SET status='暂停营业' WHERE id=101");
        assertThat(run(BASE).sources()).isEmpty();
        assertThat(search.detail(101, plan).answer()).contains("暂停营业", "不再推荐");
        jdbc.update("UPDATE restaurant SET status='营业中' WHERE id=101");
        jdbc.update("DELETE FROM restaurant_facility WHERE restaurant_id=101 AND facility_code='parking'");
        assertThat(run(BASE).sources()).isEmpty();
        assertThat(search.detail(101, plan).answer()).contains("停车资料未提供");
        jdbc.update("UPDATE restaurant SET is_deleted=true WHERE id=101");
        assertThat(search.detail(101, plan).sources()).isEmpty();
    }

    @Test
    void e01e03CompleteRankingAndIdempotentLocation() {
        Answer rank = run("""
                {"task":"RANK","cuisines":["日料"],"limit":5}
                """);
        assertThat(rank.candidates()).hasSize(12);
        assertThat(rank.sources()).containsExactly(143L, 142L, 141L, 140L, 139L);
        jdbc.update("DELETE FROM restaurant_location WHERE id=114");
        assertThat(spatial.fill()).isOne();
        jdbc.update("UPDATE restaurant SET metadata='999,999' WHERE id=114");
        assertThat(spatial.fill()).isZero();
        assertThat(jdbc.queryForObject("SELECT longitude FROM restaurant_location WHERE id=114", Double.class))
                .isEqualTo(121.47);
    }
}
