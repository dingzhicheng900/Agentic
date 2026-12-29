package com.dzc.knowledge.controller;

import com.dzc.knowledge.advisor.RestaurantRagAdvisor;
import com.dzc.knowledge.agent.RestaurantAgent;
import com.dzc.knowledge.agent.RestaurantAgent.AgentRequest;
import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.RestaurantRepository;
import com.dzc.knowledge.description.SpatialService;
import com.dzc.knowledge.operate.vector.RestaurantIndex;
import com.dzc.knowledge.server.Answer;
import com.dzc.knowledge.server.QueryPlan;
import com.dzc.knowledge.server.QueryPlanner;
import com.dzc.knowledge.template.AnswerTemplate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class RestaurantController {
    private final RestaurantIndex index;
    private final SpatialService spatial;
    private final QueryPlanner planner;
    private final RestaurantRepository restaurants;
    private final ChatClient qa;
    private final RestaurantAgent agent;

    public RestaurantController(RestaurantIndex index, SpatialService spatial, QueryPlanner planner,
            RestaurantRepository restaurants, ChatModel model, RestaurantRagAdvisor advisor, RestaurantAgent agent) {
        this.index = index;
        this.spatial = spatial;
        this.planner = planner;
        this.restaurants = restaurants;
        this.qa = ChatClient.builder(model).defaultAdvisors(advisor).build();
        this.agent = agent;
    }

    @PostMapping("/admin/vectorize")
    public Map<String, Integer> vectorize(@RequestParam String cuisine) {
        return Map.of("processed", index.refresh(cuisine));
    }

    @PostMapping("/admin/spatial")
    public Map<String, Integer> spatial() {
        return Map.of("updated", spatial.fill());
    }

    @GetMapping("/admin/decompose")
    public Map<String, Object> decompose(@RequestParam String q) {
        QueryPlan plan = planner.plan(q, null);
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("plan", plan);
        result.put("sql", plan.sql());
        result.put("vector_query", plan.vector_query());
        return result;
    }

    @GetMapping("/qa")
    public Answer qa(@RequestParam String query) {
        return (Answer) qa.prompt().messages(new UserMessage(query)).call().chatClientResponse().context().get("answer");
    }

    @GetMapping("/restaurant/{id}")
    public Map<String, Object> restaurant(@PathVariable long id) {
        Restaurant shop = restaurants.details(List.of(id)).stream().findFirst().orElseThrow(NoSuchElementException::new);
        return Map.of("restaurant", shop, "answer", AnswerTemplate.detail(shop));
    }

    @PostMapping("/agent/chat")
    public Answer chat(@RequestBody AgentRequest request) {
        return agent.chat(request);
    }
}
