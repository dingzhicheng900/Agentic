package com.dzc.knowledge.template;

import static com.dzc.knowledge.template.Text.render;

import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.Restaurant.Dish;
import com.dzc.knowledge.description.Restaurant.Hours;
import com.dzc.knowledge.server.BusinessQuery.Failure;
import com.dzc.knowledge.server.Evidence;
import com.dzc.knowledge.server.QueryPlan;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.stream.Collectors;

public final class AnswerTemplate {
    private static final String SHOP = """
            ${name}（#${id}，${cuisine}，${district}） · ${status}
            参考人均 ${price}。评分 ${rating}（${samples} 条）。
            设施记录 — ${facilities}
            常规时段 — ${hours}
            """;
    private static final String COUNT = """
            截至 ${asOf}（上海时间），按已收录的模拟分店资料，${scope}。另有 ${unknown} 家时段未知。
            """;
    private static final String DETAIL = """
            招牌菜 — ${dishes}
            ${shop}
            地址 — ${address}。全店座位 — ${seats}。
            ${checks}
            """;

    private AnswerTemplate() {}

    public static String count(QueryPlan plan, int matches, int unknown) {
        String scope = plan.moment() == null ? render("匹配 ${n} 家", "n", matches)
                : render("按周${day} ${time} 的常规时段预计 ${n} 家营业",
                        "day", weekday(plan.weekday()), "time", plan.moment(), "n", matches);
        return render(COUNT, "asOf", plan.asOf(), "scope", scope, "unknown", unknown);
    }

    public static String shop(Restaurant r, QueryPlan plan, BigDecimal rating, long samples, Double distance,
                              Evidence evidence) {
        String details = summary(r, plan.moment() == null ? 0 : plan.weekday(), rating, samples, distance);
        String preference = "";
        if (plan.vector_query() != null) {
            preference = evidence.polarity() == 0
                    ? render("“${preference}”暂无本店依据，程度未知。", "preference", plan.vector_query())
                    : render("${source}提到“${text}”，${position}该偏好，仅供参考，实际体验可能不同。",
                            "source", evidence.source(), "text", evidence.quote(),
                            "position", evidence.polarity() > 0 ? "支持" : "不支持");
        }
        String time = plan.moment() == null ? "" : render("周${day} ${time} 按常规时段预计营业。",
                "day", weekday(plan.weekday()), "time", plan.moment());
        String dish = plan.filters().dish() != null || Boolean.TRUE.equals(plan.filters().signature())
                || plan.filters().spicy() != null || plan.filters().maxDishPrice() != null
                ? render("符合条件的菜品 — ${dishes}", "dishes", matchingDishes(r, plan)) : "";
        return String.join("\n", details, time, dish, preference, checks(r, plan.filters().people()))
                .replaceAll("\\n+", "\n");
    }

    private static String matchingDishes(Restaurant r, QueryPlan plan) {
        QueryPlan.Filters f = plan.filters();
        return r.dishes().stream().filter(d -> f.dish() == null || f.dish().equals(d.name()))
                .filter(d -> !Boolean.TRUE.equals(f.signature()) || d.signature())
                .filter(d -> f.spicy() == null || f.spicy().equals(d.spicy()))
                .filter(d -> f.maxDishPrice() == null || d.price() != null && d.price().compareTo(f.maxDishPrice()) <= 0)
                .map(d -> render("${dish}（${price}，辣度 ${spicy}）", "dish", d.name(), "price", money(d.price()),
                        "spicy", d.spicy())).collect(Collectors.joining("、"));
    }

    public static String detail(Restaurant r) {
        String signatures = r.dishes().stream().filter(Dish::signature).map(Dish::name).collect(Collectors.joining("、"));
        return render(DETAIL, "dishes", signatures, "shop", summary(r, 0, r.rating(), r.reviews(), null),
                "address", r.address(), "seats", r.seats(), "checks", checks(r, null));
    }

    private static String summary(Restaurant r, int day, BigDecimal rating, long samples, Double distance) {
        String facilities = r.facilities().stream().map(f -> f.note() == null || f.note().isBlank() ? f.name()
                : render("${name}（${note}）", "name", f.name(), "note", f.note())).collect(Collectors.joining("、"));
        String hours = r.hours().stream().filter(h -> day == 0 || day == h.day()
                || (day + 5) % 7 + 1 == h.day() && overnight(h))
                .map(AnswerTemplate::period).collect(Collectors.joining("，"));
        String info = render(SHOP, "name", r.name(), "id", r.id(), "cuisine", r.cuisine(), "district", r.district(),
                "status", r.status(), "price", money(r.price()), "samples", samples, "facilities", facilities,
                "rating", rating == null ? null : rating.setScale(2, RoundingMode.HALF_UP), "hours", hours);
        return distance == null ? info : String.join("\n", info,
                render("直线距离约 ${meters} 米。", "meters", Math.round(distance)));
    }

    private static String weekday(int day) {
        return "一二三四五六日".substring(day - 1, day);
    }

    private static boolean overnight(Hours h) {
        return !h.closed() && h.end().compareTo(h.start()) < 0;
    }

    private static String period(Hours h) {
        return render("周${day} ${range}", "day", weekday(h.day()), "range", h.closed() ? "休息，无新时段"
                : render(overnight(h) ? "${start}～次日${end}" : "${start}～${end}",
                        "start", h.start().substring(0, 5), "end", h.end().substring(0, 5)));
    }

    private static String checks(Restaurant r, Integer people) {
        String size = people == null ? "所需" : render("${people} 人", "people", people);
        return String.join(" ", "请向门店确认当日营业、余位和实付金额，暂无实时预订数据。",
                r.has("private_room") ? render("请核实${size}包间容量和最低消费算法。", "size", size)
                        : "包间资料未提供。",
                r.has("parking") ? "请核实停车收费，无法保证免费。" : "停车资料未提供。",
                "儿童游乐区未提供资料，待核实。");
    }

    public static String reason(Restaurant r, Failure issue, QueryPlan plan) {
        String reason = switch (issue.key()) {
            case "private_room" -> "包间情况待核实";
            case "parking" -> "停车情况待核实";
            case "包间最低消费" -> render("${note}，超过总预算 ${budget}", "note", r.note("private_room"),
                    "budget", money(plan.filters().totalBudget()));
            case "包间容量" -> render("${note}，坐不下 ${people} 人", "note", r.note("private_room"),
                    "people", plan.filters().people());
            case "人均上限" -> issue.unknown() ? "人均未知"
                    : render("参考人均 ${price}，超出上限 ${gap}，如能接受该价格可再考虑",
                            "price", money(r.price()), "gap", money(r.price().subtract(plan.filters().maxPrice())));
            case "菜品", "任选设施", "wifi", "accessible", "pet_friendly", "takeout" ->
                    render("${key} 缺少匹配记录，待核实", "key", issue.key());
            default -> render(issue.unknown() ? "${key}未知，待核实" : "${key}不符合", "key", issue.key());
        };
        return render("${name}（#${id}）${reason}。", "name", r.name(), "id", r.id(), "reason", reason);
    }

    private static String money(BigDecimal price) {
        return price == null ? "未提供" : render("${amount} 元", "amount", price.stripTrailingZeros().toPlainString());
    }
}
