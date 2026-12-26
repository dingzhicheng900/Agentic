package com.dzc.mastercontrol.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GraphControllerTest {

    private static final String ANSWER = "你在小熊文具店买了蓝色书包，预计明天下午送达。";

    @Autowired
    private MockMvc mvc;

    @Test
    void runsExampleWithNoBody() throws Exception {
        mvc.perform(post("/api/graph/run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").isNotEmpty())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.answer").value(ANSWER));
    }

    @Test
    void resumesByRunIdOnlyOnce() throws Exception {
        byte[] response = mvc.perform(post("/api/graph/pause")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"请帮我查星河商城 1024 号订单什么时候到？\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"))
                .andExpect(jsonPath("$.answer").isEmpty())
                .andReturn().getResponse().getContentAsByteArray();
        String id = JsonMapper.shared().readTree(response).get("runId").asString();

        mvc.perform(post("/api/graph/resume/{runId}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value(id))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.answer").value(ANSWER));
        mvc.perform(post("/api/graph/resume/{runId}", id)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidQuestionAndUnknownOrder() throws Exception {
        mvc.perform(post("/api/graph/run").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/graph/pause").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"星河商城 999 号订单\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("演示数据只包含星河商城 1024 号订单"));
        mvc.perform(post("/api/graph/resume/{runId}", "unknown")).andExpect(status().isNotFound());
    }
}
