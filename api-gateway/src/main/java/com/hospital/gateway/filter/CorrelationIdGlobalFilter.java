package com.hospital.gateway.filter;

import com.hospital.common.correlation.CorrelationIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Điểm vào duy nhất của Correlation ID: nhận hoặc sinh X-Correlation-Id, chuyển tiếp xuống mọi service,
 * trả lại cho client và ghi access log (kèm correlationId) cho từng request qua gateway.
 */
@Component
public class CorrelationIdGlobalFilter implements GlobalFilter, Ordered {

    public static final String EXCHANGE_ATTRIBUTE = "hospital.correlationId";

    private static final Logger ACCESS_LOG = LoggerFactory.getLogger("http.access");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String correlationId = CorrelationIds.resolve(exchange.getRequest().getHeaders()
                .getFirst(CorrelationIds.HEADER));
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> headers.set(CorrelationIds.HEADER, correlationId)).build();
        ServerWebExchange mutated = exchange.mutate().request(request).build();
        mutated.getAttributes().put(EXCHANGE_ATTRIBUTE, correlationId);
        // Đặt ở beforeCommit để ghi đè header X-Correlation-Id mà service phía sau có thể đã trả về.
        mutated.getResponse().beforeCommit(() -> {
            mutated.getResponse().getHeaders().set(CorrelationIds.HEADER, correlationId);
            return Mono.empty();
        });
        long start = System.nanoTime();
        return chain.filter(mutated).doFinally(signal -> logAccess(mutated, correlationId, start));
    }

    private static void logAccess(ServerWebExchange exchange, String correlationId, long startNanos) {
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        HttpStatusCode status = exchange.getResponse().getStatusCode();
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        try (MDC.MDCCloseable ignored = MDC.putCloseable(CorrelationIds.MDC_KEY, correlationId)) {
            ACCESS_LOG.info("{} {} -> {} route={} ({} ms)", exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath().value(), status == null ? "-" : status.value(),
                    route == null ? "-" : route.getId(), elapsedMs);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
