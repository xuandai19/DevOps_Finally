package com.hospital.gateway.filter;

import com.hospital.common.security.Hmac;
import com.hospital.common.security.Secrets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Fail-closed: mọi request được gateway định tuyến phải gửi đúng X-Api-Key. Nếu GATEWAY_API_KEY rỗng hoặc còn
 * placeholder thì TỪ CHỐI tất cả (503), không bao giờ cho qua.
 */
@Component
public class ApiKeyGlobalFilter implements GlobalFilter, Ordered {

    public static final String HEADER = "X-Api-Key";

    private static final Logger LOG = LoggerFactory.getLogger(ApiKeyGlobalFilter.class);

    private final String expectedKey;

    public ApiKeyGlobalFilter(@Value("${gateway.security.api-key}") String apiKey) {
        this.expectedKey = Secrets.isMissingOrPlaceholder(apiKey) ? null : apiKey;
        if (this.expectedKey == null) {
            LOG.error("gateway_api_key_not_configured - mọi request sẽ bị từ chối");
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (expectedKey == null) {
            return GatewayErrors.write(exchange, HttpStatus.SERVICE_UNAVAILABLE, "GATEWAY_MISCONFIGURED",
                    "Gateway chưa được cấu hình API key");
        }
        if (!Hmac.matches(expectedKey, exchange.getRequest().getHeaders().getFirst(HEADER))) {
            LOG.warn("api_key_rejected path={}", exchange.getRequest().getPath().value());
            return GatewayErrors.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Thiếu hoặc sai X-Api-Key");
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
