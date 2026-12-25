package com.hospital.gateway.filter;

import com.hospital.common.security.InternalAuth;
import com.hospital.common.security.Secrets;
import com.hospital.common.security.UserToken;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Xác thực Bearer token, cache body và ký toàn bộ request trước khi forward tới service. */
@Component
public class UserAuthGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger LOG = LoggerFactory.getLogger(UserAuthGlobalFilter.class);
    private static final String BEARER = "Bearer ";
    private final String tokenSecret;
    private final InternalAuth internalAuth;

    public UserAuthGlobalFilter(@Value("${gateway.security.user-token-secret}") String tokenSecret,
                                @Value("${app.security.internal-secret}") String internalSecret) {
        this.tokenSecret = Secrets.requireSigningSecret(tokenSecret, "GATEWAY_USER_TOKEN_SECRET");
        this.internalAuth = new InternalAuth(internalSecret);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        Optional<UserToken> token = authorization != null && authorization.startsWith(BEARER)
                ? UserToken.verify(tokenSecret, authorization.substring(BEARER.length()), Instant.now())
                : Optional.empty();
        if (token.isEmpty()) {
            LOG.warn("user_token_rejected path={}", exchange.getRequest().getPath().value());
            return GatewayErrors.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Thiếu, sai hoặc hết hạn Bearer token");
        }

        return DataBufferUtils.join(exchange.getRequest().getBody(), InternalAuth.MAX_SIGNED_BODY_BYTES)
                .map(this::readAndRelease)
                .defaultIfEmpty(new byte[0])
                .flatMap(body -> signAndForward(exchange, chain, token.get(), body))
                .onErrorResume(DataBufferLimitException.class, error -> GatewayErrors.write(exchange,
                        HttpStatus.valueOf(413), "REQUEST_TOO_LARGE", "Request body vượt quá giới hạn 1 MiB"));
    }

    private byte[] readAndRelease(DataBuffer buffer) {
        try {
            byte[] body = new byte[buffer.readableByteCount()];
            buffer.read(body);
            return body;
        } finally {
            DataBufferUtils.release(buffer);
        }
    }

    private Mono<Void> signAndForward(ServerWebExchange exchange, GatewayFilterChain chain, UserToken token,
                                      byte[] body) {
        ServerHttpRequest original = exchange.getRequest();
        String path = original.getURI().getRawPath();
        String query = original.getURI().getRawQuery();
        Map<String, String> signedHeaders = internalAuth.sign(original.getMethod().name(), path, query, body,
                token.userId(), token.role());

        ServerHttpRequest decorated = new ServerHttpRequestDecorator(original) {
            @Override
            public HttpHeaders getHeaders() {
                HttpHeaders headers = new HttpHeaders();
                headers.putAll(super.getHeaders());
                headers.remove(HttpHeaders.AUTHORIZATION);
                headers.remove(ApiKeyGlobalFilter.HEADER);
                headers.keySet().removeIf(name -> name.regionMatches(true, 0, "X-User-", 0, 7)
                        || name.regionMatches(true, 0, "X-Auth-", 0, 7));
                signedHeaders.forEach(headers::set);
                headers.remove(HttpHeaders.TRANSFER_ENCODING);
                headers.setContentLength(body.length);
                return HttpHeaders.readOnlyHttpHeaders(headers);
            }

            @Override
            public Flux<DataBuffer> getBody() {
                if (body.length == 0) {
                    return Flux.empty();
                }
                return Flux.defer(() -> Flux.just(exchange.getResponse().bufferFactory().wrap(body)));
            }
        };
        return chain.filter(exchange.mutate().request(decorated).build());
    }

    @Override
    public int getOrder() {
        // Chạy sau Gateway Retry filter nhưng trước NettyRoutingFilter để mỗi lần retry có nonce mới.
        return Ordered.LOWEST_PRECEDENCE - 1;
    }
}
