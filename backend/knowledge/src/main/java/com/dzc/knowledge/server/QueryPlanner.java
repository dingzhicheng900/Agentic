package com.dzc.knowledge.server;

import com.dzc.knowledge.description.SpatialService;
import com.dzc.knowledge.description.SpatialService.Point;
import com.dzc.knowledge.server.QueryPlan.Filters;
import com.dzc.knowledge.server.QueryPlan.Sort;
import com.dzc.knowledge.server.QueryPlan.Task;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
public class QueryPlanner {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Pattern PRICE = Pattern.compile("(?:人均(?:参考价)?|上限|改到|改成)\\D{0,6}(\\d+(?:\\.\\d+)?)");
    private static final Pattern SHOP_ID = Pattern.compile("[#＃]\\s*(\\d+)");
    private static final Pattern PARTY = Pattern.compile("([一二两三四五六七八九十\\d]+)个?人(?!均)");
    private static final Pattern RATING = Pattern.compile("(?:评分|均分)\\s*(?:至少|不低于)?\\s*(\\d+(?:\\.\\d+)?)");
    private final ChatClient client;
    private final String instructions;
    private final Clock clock;

    public QueryPlanner(ChatModel model, Clock clock) throws IOException {
        this.clock = clock;
        client = ChatClient.create(model);
        instructions = new ClassPathResource("prompts/restaurant-query-plan.st").getContentAsString(StandardCharsets.UTF_8);
    }

    public QueryPlan plan(String question, Filters previous) {
        if (question == null || question.isBlank() || question.length() > 2000) {
            throw new IllegalArgumentException("请提供具体选店条件，限 2000 字");
        }
        LocalDateTime asOf = LocalDateTime.now(clock).withNano(0);
        Matcher shop = SHOP_ID.matcher(question);
        if (shop.find() && question.matches(".*(能订|停车免费|游乐区|详情|招牌菜|营业时间).*")
                && !question.matches(".*(预算|人均|筛选|推荐|必须).*")) {
            ObjectNode detail = JSON.createObjectNode().put("task", "DETAIL").put("id", Long.parseLong(shop.group(1)));
            return new QueryPlan(question, JSON.treeToValue(detail, Filters.class), asOf, null);
        }
        String input = previous == null ? question : String.join("\n", "已确认条件", JSON.writeValueAsString(previous),
                "本轮问题", question);
        String result = client.prompt().messages(new SystemMessage(instructions), new UserMessage(input)).call().content();
        return decode(question, result, previous, asOf);
    }

    static QueryPlan decode(String q, String result, Filters previous, LocalDateTime asOf) {
        try {
            String body = result.strip().replaceFirst("(?i)^" + FENCE + "(?:json)?\\s*", "").replaceFirst(FENCE + "$", "");
            ObjectNode delta = (ObjectNode) JSON.readTree(body);
            if (delta.isEmpty()) {
                throw new IllegalArgumentException();
            }
            boolean reset = delta.path("reset").asBoolean(false);
            delta.remove("reset");
            String clarify = delta.path("clarify").asString(null);
            delta.remove("clarify");
            if (delta.isEmpty() && (clarify == null || clarify.isBlank())) {
                throw new IllegalArgumentException();
            }
            boolean detail = "DETAIL".equals(delta.path("task").asString(""));
            ObjectNode fields = previous == null || reset || detail ? JSON.createObjectNode() : JSON.valueToTree(previous);
            if (delta.hasNonNull("time")) {
                fields.remove("now");
            } else if (delta.path("now").asBoolean(false)) {
                fields.remove("day");
                fields.remove("time");
            }
            if (delta.hasNonNull("task") && !delta.has("sort") && "RANK".equals(delta.path("task").asString())) {
                fields.remove("sort");
            }
            fields.setAll(delta);
            Point origin = q.matches(".*(起点|位置|经纬|坐标|公里|米内|[(（]).*") || q.matches("[\\d.,，+\\s-]+")
                    ? SpatialService.parse(q) : null;
            if (origin != null) {
                fields.put("longitude", origin.longitude()).put("latitude", origin.latitude());
            }
            Filters filters = JSON.treeToValue(fields, Filters.class);
            if (filters.longitude() != null && origin == null && (previous == null
                    || !filters.longitude().equals(previous.longitude()) || !filters.latitude().equals(previous.latitude()))) {
                throw new IllegalArgumentException();
            }
            if (clarify == null || clarify.isBlank()) {
                clarify = validate(q, filters);
            }
            return new QueryPlan(q, filters, asOf, clarify);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("无法完整解析条件，请补充或重试");
        }
    }

    private static final String FENCE = "\u0060\u0060\u0060";

    private static String validate(String q, Filters f) {
        if (f.task() == Task.DETAIL) {
            return f.id() == null && f.name() == null && f.brand() == null ? "请指定品牌或分店" : null;
        }
        if (q.matches(".*(必须|一定要).*(订到|订得到|有空|有余位|免停车费|免费停车|儿童游乐区).*")) {
            return "缺少实时余位或相应服务资料，无法确认满足该要求，请联系门店。";
        }
        if ((f.radiusMeters() != null || f.sort() == Sort.DISTANCE) && f.longitude() == null) {
            return "请提供起点经度和纬度，例如 (121.47, 31.23)，将按直线距离筛选。";
        }
        if (f.day() != null && f.time() == null && !Boolean.TRUE.equals(f.now())) {
            return "请补充具体用餐时刻。";
        }
        for (String cuisine : List.of("粤菜", "川菜", "火锅", "日料")) {
            if (q.contains(cuisine) && !f.cuisines().contains(cuisine)) {
                throw new IllegalArgumentException();
            }
        }
        Matcher price = PRICE.matcher(q);
        if (price.find() && !q.contains("总预算") && !q.matches(".*(以上|至少|不低于).*人均.*")
                && f.minPrice() == null && (f.maxPrice() == null
                || f.maxPrice().compareTo(new BigDecimal(price.group(1))) != 0)) {
            throw new IllegalArgumentException();
        }
        Matcher party = PARTY.matcher(q);
        Matcher rating = RATING.matcher(q);
        Matcher shop = SHOP_ID.matcher(q);
        if (party.find() && !Integer.valueOf(RoomPolicy.number(party.group(1))).equals(f.people())
                || rating.find() && (f.minRating() == null || f.minRating().compareTo(new BigDecimal(rating.group(1))) != 0)
                || shop.find() && !Long.valueOf(shop.group(1)).equals(f.id())) {
            throw new IllegalArgumentException();
        }
        if (q.contains("包间") && !f.facilities().contains("private_room")
                || q.contains("停车") && !f.facilities().contains("parking")
                || q.contains("至少有一项") && !Boolean.TRUE.equals(f.anyFacility())
                || q.contains("包间") && q.contains("停车") && Boolean.TRUE.equals(f.anyFacility())
                   && !q.matches(".*(至少一|至少有一|任选|或|一个就|任一).*")
                || q.contains("人民广场") && !"人民广场".equals(f.district())
                || q.matches(".*\\d+\\s*(公里|千米).*") && f.radiusMeters() == null
                || q.contains("总预算") && f.totalBudget() == null
                || q.contains("现在") && !Boolean.TRUE.equals(f.now())
                || q.matches(".*周[一二三四五六日天].*") && f.day() == null) {
            throw new IllegalArgumentException();
        }
        return null;
    }
}
