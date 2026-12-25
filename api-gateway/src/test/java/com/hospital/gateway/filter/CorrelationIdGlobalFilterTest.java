package com.hospital.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import com.hospital.common.correlation.CorrelationIds;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class CorrelationIdGlobalFilterTest {

    private final CorrelationIdGlobalFilter filter = new CorrelationIdGlobalFilter();

    @Test
    void forwardsIncomingIdAndReturnsItToClient() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/patients")
                .header(CorrelationIds.HEADER, "demo-42").build());
        AtomicReference<String> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex.getRequest().getHeaders().getFirst(CorrelationIds.HEADER));
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        exchange.getResponse().setComplete().block();

        assertThat(forwarded.get()).isEqualTo("demo-42");
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIds.HEADER)).isEqualTo("demo-42");
    }

    @Test
    void generatesIdWhenClientSendsNone() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/patients")
                .build());
        AtomicReference<String> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex.getRequest().getHeaders().getFirst(CorrelationIds.HEADER));
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        exchange.getResponse().setComplete().block();

        assertThat(forwarded.get()).hasSize(36);
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIds.HEADER)).isEqualTo(forwarded.get());
    }
}
