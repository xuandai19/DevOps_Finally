package com.hospital.common.http;

import com.hospital.common.error.BusinessException;
import com.hospital.common.resilience.RetryExecutor;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Gọi REST sang service khác với timeout (cấu hình ở request factory) và retry có giới hạn
 * cho lỗi tạm thời. Lỗi vĩnh viễn 4xx không được retry.
 */
public class RemoteCaller {

    private static final Logger LOG = LoggerFactory.getLogger(RemoteCaller.class);

    private final String serviceName;
    private final RestClient client;
    private final RetryExecutor retry;

    public RemoteCaller(String serviceName, RestClient client, RetryExecutor retry) {
        this.serviceName = serviceName;
        this.client = client;
        this.retry = retry;
    }

    public <T> T get(String uriTemplate, Class<T> type, Object... uriVariables) {
        return execute("GET " + uriTemplate,
                () -> client.get().uri(uriTemplate, uriVariables).retrieve().body(type));
    }

    public <T> T get(String uriTemplate, ParameterizedTypeReference<T> type, Object... uriVariables) {
        return execute("GET " + uriTemplate,
                () -> client.get().uri(uriTemplate, uriVariables).retrieve().body(type));
    }

    private <T> T execute(String operation, Supplier<T> call) {
        try {
            return retry.execute(serviceName + " " + operation, call, RemoteCaller::isTransient);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new RemoteNotFoundException(serviceName + " trả về 404 cho " + operation);
        } catch (ResourceAccessException ex) {
            LOG.error("downstream_unavailable service={} operation={} cause={}", serviceName, operation,
                    ex.getMessage());
            throw BusinessException.unavailable("DOWNSTREAM_UNAVAILABLE",
                    "Dịch vụ " + serviceName + " tạm thời không phản hồi");
        } catch (RestClientResponseException ex) {
            LOG.error("downstream_error service={} operation={} status={}", serviceName, operation,
                    ex.getStatusCode().value());
            if (ex.getStatusCode().is5xxServerError()) {
                throw BusinessException.unavailable("DOWNSTREAM_UNAVAILABLE",
                        "Dịch vụ " + serviceName + " đang gặp sự cố");
            }
            throw BusinessException.badGateway("DOWNSTREAM_ERROR",
                    "Dịch vụ " + serviceName + " từ chối yêu cầu (" + ex.getStatusCode().value() + ")");
        }
    }

    /** Lỗi tạm thời: lỗi I/O, timeout, 502/503/504, 429. */
    static boolean isTransient(Throwable ex) {
        if (ex instanceof ResourceAccessException) {
            return true;
        }
        if (ex instanceof HttpServerErrorException server) {
            int code = server.getStatusCode().value();
            return code == HttpStatus.BAD_GATEWAY.value() || code == HttpStatus.SERVICE_UNAVAILABLE.value()
                    || code == HttpStatus.GATEWAY_TIMEOUT.value();
        }
        return ex instanceof HttpClientErrorException client
                && client.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value();
    }
}
