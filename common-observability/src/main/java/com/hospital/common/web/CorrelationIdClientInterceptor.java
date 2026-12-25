package com.hospital.common.web;

import com.hospital.common.correlation.CorrelationIds;
import java.io.IOException;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/** Chuyển tiếp Correlation ID sang service được gọi để log xuyên dịch vụ truy vết được. */
public class CorrelationIdClientInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body,
                                        ClientHttpRequestExecution execution) throws IOException {
        String correlationId = CorrelationIds.current();
        if (correlationId != null) {
            request.getHeaders().set(CorrelationIds.HEADER, correlationId);
        }
        return execution.execute(request, body);
    }
}
