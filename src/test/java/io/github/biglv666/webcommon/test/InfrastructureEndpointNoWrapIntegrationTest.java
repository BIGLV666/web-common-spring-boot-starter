package io.github.biglv666.webcommon.test;

import io.github.biglv666.apigovernance.management.FakeGovernanceManagementController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 回归：Actuator 与 api-governance 管理接口的原生响应不能被统一 Result 包络改写
 * （曾有 /actuator/prometheus 被包装成 Result 导致 ByteArrayHttpMessageConverter 500）。
 */
@SpringBootTest(classes = {TestApplication.class,
        InfrastructureEndpointNoWrapIntegrationTest.Fixtures.class})
@AutoConfigureMockMvc
class InfrastructureEndpointNoWrapIntegrationTest {

    @Configuration
    @Import({org.springframework.boot.webmvc.actuate.endpoint.web.FakeActuatorController.class,
            FakeGovernanceManagementController.class})
    static class Fixtures {
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void actuatorPrometheusBytesAreNotWrapped() throws Exception {
        mockMvc.perform(get("/fake-actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("demo_metric 1")))
                .andExpect(content().string(not(containsString("\"code\":0"))));
    }

    @Test
    void governanceManagementArrayIsNotWrapped() throws Exception {
        mockMvc.perform(get("/fake-governance/metrics"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"p99Ms\":42")))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("[")));
    }
}
