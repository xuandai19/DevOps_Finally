package com.hospital.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class ApiKeyGlobalFilterTest {

    private final AtomicBoolean chainCalled = new AtomicBoolean();
    private final GatewayFilterChain chain = ex -> {
        chainCalled.set(true);
        return Mono.empty();
    };

    private MockServerWebExchange run(String configuredKey, String providedKey) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.get("/api/patients");
        if (providedKey != null) {
            builder.header(ApiKeyGlobalFilter.HEADER, providedKey);
        }
        MockServerWebExchange exchange = MockServerWebExchange.from(builder.build());
        new ApiKeyGlobalFilter(configuredKey).filter(exchange, chain).block();
        return exchange;
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "nope", "s3cret "})
    void rejectsMissingEmptyOrWrongClientKey(String provided) {
        MockServerWebExchange exchange = run("s3cret", provided);

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(chainCalled).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "CHANGE_ME", "CHANGE_ME_gateway_api_key", "${GATEWAY_API_KEY}"})
    void failsClosedWhenServerKeyIsNotConfigured(String configured) {
        // Kể cả khi client gửi đúng chuỗi placeholder cũng không được qua.
        MockServerWebExchange exchange = run(configured, configured);

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(chainCalled).isFalse();
    }

    @Test
    void acceptsCorrectKey() {
        run("s3cret", "s3cret");

        assertThat(chainCalled).isTrue();
    }
}
