package com.dzc.knowledge.agent;

import com.dzc.knowledge.server.Answer;
import com.dzc.knowledge.server.QueryPlan;
import com.dzc.knowledge.server.RestaurantSearch;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;

/** 每轮独享，工具只能执行本轮确认的条件，不能改变指代或扩大检索范围。 */
@Slf4j
public class RestaurantTools {
    private final RestaurantSearch search;
    private final QueryPlan plan;
    private final Long target;
    private Answer verified;

    RestaurantTools(RestaurantSearch search, QueryPlan plan, Long target) {
        this.search = search;
        this.plan = plan;
        this.target = target;
    }

    @Tool(description = "按本轮原始问题及已确认的条件搜索餐厅，query 填本轮原话", returnDirect = true)
    public Answer searchRestaurants(String query) {
        return run("searchRestaurants", plan == null ? null : plan.sql());
    }

    @Tool(description = "按结构化条件检索，sql 必须原封不动复制给定的只读计划", returnDirect = true)
    public Answer queryByCondition(String sql) {
        if (target != null || plan == null || !plan.sql().equals(sql)) {
            throw new IllegalArgumentException("拒绝非本轮 SQL");
        }
        return run("queryByCondition", sql);
    }

    @Tool(description = "回查本轮已指定的分店 ID", returnDirect = true)
    public Answer getRestaurantDetail(long id) {
        if (target == null || target != id) {
            throw new IllegalArgumentException("请核实分店编号");
        }
        return run("getRestaurantDetail", null);
    }

    private synchronized Answer run(String tool, String sql) {
        if (verified == null) {
            verified = target != null ? search.detail(target, plan) : search.search(plan, sql);
            log.info("tool={} sources={}", tool, verified.sources());
        }
        return verified;
    }

    Answer verified() {
        return verified;
    }
}
