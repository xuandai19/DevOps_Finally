package com.hospital.common.http;

import com.hospital.common.resilience.RetryExecutor;
import com.hospital.common.security.InternalAuth;
import com.hospital.common.security.Role;
import com.hospital.common.web.CorrelationIdClientInterceptor;
import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Tạo RemoteCaller với timeout kết nối/đọc, truyền Correlation ID và retry có giới hạn. */
public class RemoteCallerFactory {

    private final RestClient.Builder builder;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final int maxAttempts;
    private final long initialBackoffMs;

    private final InternalAuth internalAuth;

    public RemoteCallerFactory(RestClient.Builder builder, int connectTimeoutMs, int readTimeoutMs,
                               int maxAttempts, long initialBackoffMs, InternalAuth internalAuth) {
        this.builder = builder;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
        this.maxAttempts = maxAttempts;
        this.initialBackoffMs = initialBackoffMs;
        this.internalAuth = internalAuth;
    }

    public RemoteCaller create(String serviceName, String baseUrl) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        RestClient client = builder.clone()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(new CorrelationIdClientInterceptor())
                // Ký lại ở mỗi lần thử (kể cả retry) để timestamp luôn mới.
                .requestInterceptor((request, body, execution) -> {
                    internalAuth.sign(request.getMethod().name(), request.getURI().getRawPath(),
                            request.getURI().getRawQuery(), body, InternalAuth.SERVICE_ID, Role.SERVICE)
                            .forEach(request.getHeaders()::set);
                    return execution.execute(request, body);
                })
                .defaultHeader("Accept", "application/json")
                .build();
        RetryExecutor retry = new RetryExecutor(maxAttempts, Duration.ofMillis(initialBackoffMs), 2.0,
                Duration.ofSeconds(2));
        return new RemoteCaller(serviceName, client, retry);
    }
}
