package com.dzc.knowledge.server;

import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.RestaurantRepository;
import com.dzc.knowledge.server.QueryPlan.Task;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BusinessQuery {
    private final NamedParameterJdbcTemplate jdbc;
    private final RestaurantRepository repository;

    public BusinessQuery(NamedParameterJdbcTemplate jdbc, RestaurantRepository repository) {
        this.jdbc = jdbc;
        this.repository = repository;
    }

    public record Failure(String key, boolean unknown) {}
    record Row(long id, Double distance, BigDecimal rating, long samples, List<Failure> failures) {}
    record Candidate(Restaurant shop, Row row, List<Failure> failures) {}
    record Snapshot(List<Candidate> eligible, List<Candidate> near, int unknownHours, List<String> keys) {}

    @Transactional(readOnly = true, timeout = 6, isolation = Isolation.REPEATABLE_READ)
    public Snapshot fetch(QueryPlan plan, String suppliedSql) {
        SqlPlan sql = SqlPlan.compile(plan);
        sql.verify(suppliedSql);
        List<Candidate> checked = check(plan, rows(sql, false));
        List<Candidate> eligible = checked.stream().filter(c -> c.failures().isEmpty()).toList();
        if ((!eligible.isEmpty() && plan.filters().task() != Task.COUNT) || plan.filters().task() == Task.DETAIL) {
            return new Snapshot(eligible, List.of(), 0, sql.keys());
        }
        // 同一快照中一次投影所有谓词，恰好一项失败等价于只撤掉该条件后复查。
        List<Row> close = rows(sql, true).stream().filter(row -> row.failures().size() <= 1).toList();
        List<Candidate> near = check(plan, close).stream().filter(c -> c.failures().size() == 1).toList();
        int unknown = (int) near.stream().filter(c -> c.failures().contains(new Failure("时段", true))).count();
        return new Snapshot(eligible, near, unknown, sql.keys());
    }

    private List<Row> rows(SqlPlan sql, boolean diagnostic) {
        List<Row> rows = jdbc.query(diagnostic ? sql.diagnostics() : sql.sql(), sql.params(), (rs, n) -> {
            List<Failure> failures = new ArrayList<>();
            if (diagnostic) {
                for (int i = 0; i < sql.keys().size(); i++) {
                    Boolean ok = rs.getObject(i + 5, Boolean.class);
                    if (!Boolean.TRUE.equals(ok)) {
                        failures.add(new Failure(sql.keys().get(i), ok == null));
                    }
                }
            }
            return new Row(rs.getLong(1), rs.getObject(2, Double.class), rs.getBigDecimal(3), rs.getLong(4), failures);
        });
        if (rows.size() > SqlPlan.CAP) {
            throw new IllegalArgumentException("候选超过查询上限，无法完整判断，请缩小范围。");
        }
        return rows;
    }

    private List<Candidate> check(QueryPlan plan, List<Row> rows) {
        Map<Long, Restaurant> shops = repository.details(rows.stream().map(Row::id).toList())
                .stream().collect(Collectors.toMap(Restaurant::id, Function.identity()));
        List<Candidate> result = new ArrayList<>();
        for (Row row : rows) {
            Restaurant shop = shops.get(row.id());
            List<Failure> failures = new ArrayList<>(row.failures());
            RoomPolicy.check(shop, plan.filters(), failures);
            result.add(new Candidate(shop, row, failures));
        }
        return result;
    }
}
