package com.dzc.knowledge.server;

import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.RestaurantRepository;
import com.dzc.knowledge.operate.vector.RestaurantIndex;
import com.dzc.knowledge.operate.vector.RestaurantIndex.Matches;
import com.dzc.knowledge.server.BusinessQuery.Candidate;
import com.dzc.knowledge.server.BusinessQuery.Snapshot;
import com.dzc.knowledge.server.QueryPlan.Sort;
import com.dzc.knowledge.server.QueryPlan.Task;
import com.dzc.knowledge.template.AnswerTemplate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class RestaurantSearch {
    private final BusinessQuery business;
    private final RestaurantRepository restaurants;
    private final RestaurantIndex index;

    public RestaurantSearch(BusinessQuery business, RestaurantRepository restaurants, RestaurantIndex index) {
        this.business = business;
        this.restaurants = restaurants;
        this.index = index;
    }

    public Answer search(QueryPlan plan, String sql) {
        if (plan.clarify() != null) {
            return Answer.message(plan.clarify());
        }
        Snapshot snapshot = business.fetch(plan, sql);
        String preference = plan.vector_query();
        Matches matches = new Matches(Map.of(), false);
        if (preference != null && plan.filters().sort() == Sort.DEFAULT && !snapshot.eligible().isEmpty()
                && plan.filters().task() == Task.SEARCH) {
            matches = index.search(preference, snapshot.eligible().stream().map(Candidate::shop).toList());
            // 外部调用不占用事务；返回前在新快照上再次核对硬条件。
            snapshot = business.fetch(plan, sql);
        }
        Answer answer = answer(plan, snapshot, matches);
        log.info("task={} filters={} hits={} displayed={}", plan.filters().task(), snapshot.keys(),
                snapshot.eligible().size(), answer.sources());
        return answer;
    }

    public Answer detail(long id, QueryPlan previous) {
        List<Restaurant> found = restaurants.details(List.of(id));
        if (found.isEmpty()) {
            return Answer.message("该分店已删除或不存在，无法提供详情。");
        }
        Restaurant shop = found.getFirst();
        String text = AnswerTemplate.detail(shop);
        if (previous != null && previous.filters().task() != Task.DETAIL && previous.clarify() == null
                && business.fetch(previous, previous.sql()).eligible().stream().noneMatch(c -> c.shop().id() == id)) {
            text = String.join("\n", "该店已不符合上轮条件，不再推荐。", text);
        }
        return new Answer(text, List.of(id), List.of());
    }

    private Answer answer(QueryPlan plan, Snapshot snapshot, Matches matches) {
        List<Candidate> all = snapshot.eligible();
        List<Long> ids = all.stream().map(c -> c.shop().id()).toList();
        if (plan.filters().task() == Task.COUNT) {
            return new Answer(AnswerTemplate.count(plan, ids.size(), snapshot.unknownHours()), List.of(), ids);
        }
        if (all.isEmpty()) {
            String reason = snapshot.near().stream().limit(5)
                    .map(c -> AnswerTemplate.reason(c.shop(), c.failures().getFirst(), plan))
                    .collect(Collectors.joining("\n"));
            return Answer.message(String.join("\n", "暂无可确认的匹配。", reason).strip());
        }
        if (plan.filters().task() == Task.DETAIL) {
            if (ids.size() > 1) {
                return new Answer("请选择具体分店。\n" + all.stream()
                        .map(c -> c.shop().name()).collect(Collectors.joining("、")), ids, ids);
            }
            return new Answer(AnswerTemplate.detail(all.getFirst().shop()), ids, ids);
        }
        List<Ranked> selected = all.stream().map(c -> new Ranked(c, Evidence.find(c.shop(), plan.vector_query()),
                        matches.scores().getOrDefault(c.shop().id(), 0.0)))
                .sorted(order(plan.filters().sort())).limit(plan.filters().limit()).toList();
        String body = selected.stream().map(hit -> AnswerTemplate.shop(hit.c().shop(), plan, hit.c().row().rating(),
                hit.c().row().samples(), hit.c().row().distance(), hit.evidence())).collect(Collectors.joining("\n\n"));
        if (matches.failed()) {
            body = String.join("\n", "偏好向量检索失败，未比较语义相似度，仅核对本店文字记录。", body);
        }
        if (plan.filters().task() == Task.RANK) {
            body = String.join("\n", AnswerTemplate.count(plan, ids.size(), snapshot.unknownHours()), body);
        }
        return new Answer(body, selected.stream().map(r -> r.c().shop().id()).toList(), ids);
    }

    record Ranked(Candidate c, Evidence evidence, double score) {}

    static Comparator<Ranked> order(Sort sort) {
        Comparator<Ranked> id = Comparator.comparingLong(r -> r.c().shop().id());
        Comparator<Ranked> distance = Comparator.comparing(r -> r.c().row().distance(),
                Comparator.nullsLast(Comparator.naturalOrder()));
        return switch (sort) {
            case RATING -> Comparator.comparing((Ranked r) -> r.c().row().rating(), Comparator.reverseOrder())
                    .thenComparing(Comparator.comparingLong((Ranked r) -> r.c().row().samples()).reversed())
                    .thenComparing(id);
            case PRICE -> Comparator.comparing((Ranked r) -> r.c().shop().price()).thenComparing(id);
            case DISTANCE -> distance.thenComparing(id);
            case DEFAULT -> Comparator.comparingInt((Ranked r) -> r.evidence().polarity()).reversed()
                    .thenComparing(Comparator.comparingDouble((Ranked r) ->
                            r.evidence().polarity() > 0 ? r.score() : 0).reversed())
                    .thenComparing(distance).thenComparing(id);
        };
    }
}
