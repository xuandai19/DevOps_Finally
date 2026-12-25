package com.hospital.appointment.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hospital.appointment.service.AppointmentService;
import com.hospital.common.idempotency.IdempotencyService;
import com.hospital.common.error.GlobalExceptionHandler;
import com.hospital.common.security.InternalAuth;
import com.hospital.common.security.Role;
import com.hospital.common.web.InternalAuthFilter;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockServletContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AppointmentControllerTest {

    private final InternalAuth auth = new InternalAuth("web-test-secret-0123456789-abcdefgh");
    private final AppointmentService service = mock(AppointmentService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppointmentController(service, mock(IdempotencyService.class)))
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new InternalAuthFilter(auth)).build();
    private final UUID me = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String method, String path,
                                             Role role) {
        MockHttpServletRequest built = request.buildRequest(new MockServletContext());
        auth.sign(method, path, built.getQueryString(), built.getContentAsByteArray(), me, role)
                .forEach(request::header);
        return request;
    }

    @Test
    void listIsScopedByRole() throws Exception {
        String path = "/api/appointments";
        mvc.perform(as(get(path), "GET", path, Role.PATIENT)).andExpect(status().isOk());
        verify(service).list(me, null, null, 0, 20);
        mvc.perform(as(get(path), "GET", path, Role.DOCTOR)).andExpect(status().isOk());
        verify(service).list(null, me, null, 0, 20);
        mvc.perform(as(get(path).param("patientId", other.toString()), "GET", path, Role.PATIENT))
                .andExpect(status().isForbidden());
        mvc.perform(as(get(path).param("doctorId", other.toString()), "GET", path, Role.DOCTOR))
                .andExpect(status().isForbidden());
    }

    @Test
    void patientCannotBookForSomeoneElse() throws Exception {
        String path = "/api/appointments";
        String body = "{\"patientId\":\"" + other + "\",\"doctorId\":\"" + other
                + "\",\"slotStart\":\"2030-01-01T01:00:00Z\"}";

        mvc.perform(as(post(path).header("Idempotency-Key", "k").contentType("application/json").content(body),
                "POST", path, Role.PATIENT)).andExpect(status().isForbidden());
        verify(service, never()).prepare(any());
    }
}
