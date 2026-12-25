package com.hospital.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hospital.common.security.InternalAuth;
import com.hospital.common.security.Role;
import com.hospital.common.security.UserToken;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class UserAuthGlobalFilterTest {

    private static final String TOKEN_SECRET = "test-token-secret-0123456789-abcdef";
    private static final String INTERNAL_SECRET = "test-internal-secret-0123456789-abc";

    private final UserAuthGlobalFilter filter = new UserAuthGlobalFilter(TOKEN_SECRET, INTERNAL_SECRET);
    private final AtomicReference<HttpHeaders> forwarded = new AtomicReference<>();
    private final AtomicReference<ServerHttpRequest> forwardedRequest = new AtomicReference<>();
    private final AtomicReference<byte[]> forwardedBody = new AtomicReference<>();
    private final GatewayFilterChain chain = ex -> {
        forwarded.set(ex.getRequest().getHeaders());
        forwardedRequest.set(ex.getRequest());
        return DataBufferUtils.join(ex.getRequest().getBody()).map(buffer -> {
            try {
                byte[] body = new byte[buffer.readableByteCount()];
                buffer.read(body);
                forwardedBody.set(body);
                return body.length;
            } finally {
                DataBufferUtils.release(buffer);
            }
        }).then();
    };

    @Test
    void runsInsideRetryChainSoEveryAttemptCanGetAFreshNonce() {
        assertThat(filter.getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE - 1);
    }

    @Test
    void rejectsRequestWithoutTokenEvenIfClientSpoofsRoleHeader() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/patients")
                .header(InternalAuth.ROLE_HEADER, "ADMIN").build());

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded.get()).isNull();
    }

    @Test
    void replacesSpoofedHeadersWithSignedIdentity() {
        UUID userId = UUID.randomUUID();
        String token = UserToken.issue(TOKEN_SECRET, userId, Role.PATIENT, Instant.now().plusSeconds(300));
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/patients")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(InternalAuth.ROLE_HEADER, "ADMIN").build());

        filter.filter(exchange, chain).block();

        HttpHeaders headers = forwarded.get();
        assertThat(headers.get(InternalAuth.ROLE_HEADER)).containsExactly("PATIENT");
        assertThat(headers.getFirst(HttpHeaders.AUTHORIZATION)).isNull();
        assertThat(new InternalAuth(INTERNAL_SECRET).verify("GET", "/api/patients", null, new byte[0],
                headers.getFirst(InternalAuth.USER_ID_HEADER), headers.getFirst(InternalAuth.ROLE_HEADER),
                headers.getFirst(InternalAuth.TIMESTAMP_HEADER), headers.getFirst(InternalAuth.NONCE_HEADER),
                headers.getFirst(InternalAuth.SIGNATURE_HEADER))).isPresent();
    }


    @Test
    void signsAndForwardsRawQueryAndBody() {
        UUID userId = UUID.randomUUID();
        String body = "{\"patientId\":\"" + userId + "\"}";
        String token = UserToken.issue(TOKEN_SECRET, userId, Role.PATIENT, Instant.now().plusSeconds(300));
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post(
                        "/api/appointments?doctorId=doctor-1&date=2026-12-31")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-Api-Key", "gateway-key")
                .body(body));

        filter.filter(exchange, chain).block();

        assertThat(forwardedRequest.get().getURI().getRawQuery()).isEqualTo("doctorId=doctor-1&date=2026-12-31");
        assertThat(forwardedBody.get()).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
        HttpHeaders headers = forwarded.get();
        assertThat(new InternalAuth(INTERNAL_SECRET).verify("POST", "/api/appointments",
                "doctorId=doctor-1&date=2026-12-31", forwardedBody.get(),
                headers.getFirst(InternalAuth.USER_ID_HEADER), headers.getFirst(InternalAuth.ROLE_HEADER),
                headers.getFirst(InternalAuth.TIMESTAMP_HEADER), headers.getFirst(InternalAuth.NONCE_HEADER),
                headers.getFirst(InternalAuth.SIGNATURE_HEADER))).isPresent();
        assertThat(headers.getFirst("X-Api-Key")).isNull();
    }

    @Test
    void refusesToStartWithPlaceholderSecret() {
        assertThatThrownBy(() -> new UserAuthGlobalFilter("CHANGE_ME_token_secret_0123456789abcdef",
                INTERNAL_SECRET)).isInstanceOf(IllegalStateException.class);
    }
}
