package com.hospital.examination.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hospital.examination.service.ExaminationService;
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

class ExaminationControllerTest {

    private final InternalAuth auth = new InternalAuth("web-test-secret-0123456789-abcdefgh");
    private final ExaminationService service = mock(ExaminationService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ExaminationController(service))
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
    void listByPatientEnforcesOwnership() throws Exception {
        String path = "/api/examinations";
        mvc.perform(as(get(path).param("patientId", other.toString()), "GET", path, Role.PATIENT))
                .andExpect(status().isForbidden());
        mvc.perform(as(get(path).param("patientId", other.toString()), "GET", path, Role.DOCTOR))
                .andExpect(status().isOk());
        verify(service).listByPatientAndDoctor(other, me, 0, 20);
        verify(service, never()).listByPatient(any(), anyInt(), anyInt());
    }
}
