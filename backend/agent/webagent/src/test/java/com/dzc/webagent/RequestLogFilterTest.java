package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RequestLogFilter 的控制台黑盒测试（OutputCapture 抓访问行）：traceId 沿用/拒绝/生成、
 * 响应头 X-Trace-Id、访问行含方法与路径与状态、失败体 traceId 与访问行一致。
 * 不依赖日志文件（logging.file.name 在测试里为空，只出控制台）。
 */
@org.junit.jupiter.api.extension.ExtendWith(OutputCaptureExtension.class)
class RequestLogFilterTest extends BaseIntegrationTest {

    @Autowired MockMvc mvc;
    private final ObjectMapper om = new ObjectMapper();

    /** 响应带 X-Trace-Id（自生成，32 位 hex），访问行含方法、路径、状态 */
    @Test
    void generatesTraceIdAndWritesAccessLine(CapturedOutput output) throws Exception {
        MvcResult result = mvc.perform(get("/api/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andReturn();
        String traceId = result.getResponse().getHeader("X-Trace-Id");
        assertThat(traceId).hasSize(32).matches("[0-9a-f]+");

        assertThat(output.getAll()).contains("请求完成 GET /api/actuator/health 200");
    }

    /** 带合法 X-Trace-Id 请求头：沿用，响应头原样返回 */
    @Test
    void legalIncomingTraceIdIsReused() throws Exception {
        mvc.perform(get("/api/actuator/health").header("X-Trace-Id", "abc123_XY-z"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", "abc123_XY-z"));
    }

    /** 非法 traceId（换行、超长）换成本次新生成的 */
    @Test
    void illegalTraceIdIsReplacedByGeneratedOne() throws Exception {
        MvcResult multiline = mvc.perform(get("/api/actuator/health").header("X-Trace-Id", "bad\nid"))
                .andExpect(status().isOk()).andReturn();
        String replaced = multiline.getResponse().getHeader("X-Trace-Id");
        assertThat(replaced).hasSize(32).doesNotContain("\n");

        MvcResult oversized = mvc.perform(get("/api/actuator/health").header("X-Trace-Id", "x".repeat(65)))
                .andExpect(status().isOk()).andReturn();
        assertThat(oversized.getResponse().getHeader("X-Trace-Id")).hasSize(32);
    }

    /** 401 失败体里的 traceId 与响应头一致，且访问行（带 MDC 上下文）里能找到同一个 */
    @Test
    void failureTraceIdMatchesHeaderBodyAndAccessLine(CapturedOutput output) throws Exception {
        MvcResult result = mvc.perform(get("/api/sessions"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        String traceId = result.getResponse().getHeader("X-Trace-Id");
        JsonNode body = om.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("traceId").asText()).isEqualTo(traceId);

        assertThat(output.getAll()).contains("请求完成 GET /api/sessions 401");
        assertThat(output.getAll()).contains(traceId);
    }
}
