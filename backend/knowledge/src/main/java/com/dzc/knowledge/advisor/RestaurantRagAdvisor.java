package com.dzc.knowledge.advisor;

import com.dzc.knowledge.server.Answer;
import com.dzc.knowledge.server.QueryPlan;
import com.dzc.knowledge.server.QueryPlanner;
import com.dzc.knowledge.server.RestaurantSearch;
import java.util.List;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.stereotype.Component;

/** 终止型 Advisor。拆解由独立模型调用完成，事实用模板生成，不再交给模型改写。 */
@Component
public class RestaurantRagAdvisor implements CallAdvisor {
    private final QueryPlanner planner;
    private final RestaurantSearch search;

    public RestaurantRagAdvisor(QueryPlanner planner, RestaurantSearch search) {
        this.planner = planner;
        this.search = search;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        QueryPlan plan = planner.plan(request.prompt().getUserMessage().getText(), null);
        Answer answer = search.search(plan, plan.sql());
        ChatResponse reply = new ChatResponse(List.of(new Generation(new AssistantMessage(answer.answer()))));
        return ChatClientResponse.builder().chatResponse(reply).context("answer", answer).build();
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public String getName() {
        return "restaurantRag";
    }
}
