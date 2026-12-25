package com.hospital.billing.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hospital.billing.service.InvoiceService;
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

class InvoiceControllerTest {

    private final InternalAuth auth = new InternalAuth("web-test-secret-0123456789-abcdefgh");
    private final InvoiceService service = mock(InvoiceService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new InvoiceController(service, mock(IdempotencyService.class)))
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
    void listIsScopedToPatient() throws Exception {
        String path = "/api/invoices";
        mvc.perform(as(get(path), "GET", path, Role.PATIENT)).andExpect(status().isOk());
        verify(service).list(me, null, null, 0, 20);
        mvc.perform(as(get(path).param("patientId", other.toString()), "GET", path, Role.PATIENT))
                .andExpect(status().isForbidden());
        mvc.perform(as(get(path), "GET", path, Role.DOCTOR)).andExpect(status().isForbidden());
    }

    @Test
    void adminSeesAll() throws Exception {
        mvc.perform(as(get("/api/invoices"), "GET", "/api/invoices", Role.ADMIN)).andExpect(status().isOk());
        verify(service).list(null, null, null, 0, 20);
    }
}
