package com.hospital.patient.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hospital.patient.service.PatientService;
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

class PatientControllerTest {

    private final InternalAuth auth = new InternalAuth("web-test-secret-0123456789-abcdefgh");
    private final PatientService service = mock(PatientService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PatientController(service))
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
    void unsignedOrForgedRoleHeaderIsRejected() throws Exception {
        mvc.perform(get("/api/patients")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/patients").header("X-User-Id", me.toString()).header("X-User-Role", "ADMIN"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void patientListIsLimitedToSelfAndOthersAreForbidden() throws Exception {
        mvc.perform(as(get("/api/patients"), "GET", "/api/patients", Role.PATIENT)).andExpect(status().isOk());
        verify(service).listOwn(me, 0, 20);
        verify(service, never()).list(any(), anyInt(), anyInt());
        mvc.perform(as(get("/api/patients/" + other), "GET", "/api/patients/" + other, Role.PATIENT))
                .andExpect(status().isForbidden());
        mvc.perform(as(get("/api/patients"), "GET", "/api/patients", Role.DOCTOR))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffCanListEveryone() throws Exception {
        mvc.perform(as(get("/api/patients"), "GET", "/api/patients", Role.STAFF)).andExpect(status().isOk());
        verify(service).list(isNull(), eq(0), eq(20));
    }
}
