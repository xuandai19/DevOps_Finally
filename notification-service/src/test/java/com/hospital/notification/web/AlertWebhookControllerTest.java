package com.hospital.notification.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.error.GlobalExceptionHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AlertWebhookControllerTest {

    private static final String URL = "/internal/alertmanager/webhook";
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new AlertWebhookController(meters, new ObjectMapper(), "hook-secret"))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void requiresSecret() throws Exception {
        mvc.perform(post(URL).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post(URL).header("Authorization", "Bearer wrong").content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownLabelValuesCollapseToOther() throws Exception {
        String body = "{\"alerts\":[{\"status\":\"firing\",\"labels\":{\"alertname\":\"random-123\","
                + "\"severity\":\"critical\",\"service\":\"evil\"},\"annotations\":{}}]}";

        mvc.perform(post(URL).header("Authorization", "Bearer hook-secret").content(body))
                .andExpect(status().isNoContent());

        assertThat(meters.counter("hospital.alerts.received", "status", "firing", "alertname", "other",
                "severity", "critical", "service", "other").count()).isEqualTo(1.0);
    }

    @Test
    void rejectsTooManyAlertsAndOversizedBody() throws Exception {
        String many = "{\"alerts\":[" + "{},".repeat(AlertWebhookController.MAX_ALERTS) + "{}]}";

        mvc.perform(post(URL).header("Authorization", "Bearer hook-secret").content(many))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(post(URL).header("Authorization", "Bearer hook-secret")
                        .content("x".repeat(AlertWebhookController.MAX_BODY_BYTES + 1)))
                .andExpect(status().isPayloadTooLarge());
    }
}
