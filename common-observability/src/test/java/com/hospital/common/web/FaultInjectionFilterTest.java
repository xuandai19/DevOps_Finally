package com.hospital.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class FaultInjectionFilterTest {

    @Test
    void alwaysFailsBusinessRequestsWhenRateIsOne() throws Exception {
        FaultInjectionFilter filter = new FaultInjectionFilter(1.0, 0);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest("GET", "/api/patients"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).contains("FAULT_INJECTED");
    }

    @Test
    void neverFailsActuatorEndpoints() throws Exception {
        FaultInjectionFilter filter = new FaultInjectionFilter(1.0, 0);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void passesThroughWhenRateIsZero() throws Exception {
        FaultInjectionFilter filter = new FaultInjectionFilter(0.0, 0);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest("POST", "/api/appointments"), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }
}
