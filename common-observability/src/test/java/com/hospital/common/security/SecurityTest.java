package com.hospital.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hospital.common.error.BusinessException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SecurityTest {

    private static final String SECRET = "unit-test-secret-0123456789-abcdefgh";
    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
    private static final byte[] EMPTY_BODY = new byte[0];
    private final UUID userId = UUID.randomUUID();

    private static Optional<CurrentUser> verify(InternalAuth auth, String method, String path, String query,
                                                byte[] body, Map<String, String> headers, String role) {
        return auth.verify(method, path, query, body, headers.get(InternalAuth.USER_ID_HEADER), role,
                headers.get(InternalAuth.TIMESTAMP_HEADER), headers.get(InternalAuth.NONCE_HEADER),
                headers.get(InternalAuth.SIGNATURE_HEADER));
    }

    @Test
    void internalSignatureBindsMethodPathQueryBodyIdentityAndTime() {
        InternalAuth auth = new InternalAuth(SECRET, Clock.fixed(NOW, ZoneOffset.UTC));
        byte[] body = "{\"amount\":100}".getBytes(StandardCharsets.UTF_8);
        Map<String, String> headers = auth.sign("POST", "/api/invoices", "page=1&state=PAID", body,
                userId, Role.PATIENT);

        assertThat(headers).containsKey(InternalAuth.NONCE_HEADER);
        assertThat(verify(auth, "POST", "/api/invoices", "page=1&state=PAID", body, headers, "PATIENT"))
                .contains(new CurrentUser(userId, Role.PATIENT));
        assertThat(verify(auth, "PUT", "/api/invoices", "page=1&state=PAID", body, headers, "PATIENT"))
                .isEmpty();
        assertThat(verify(auth, "POST", "/api/invoices/other", "page=1&state=PAID", body, headers, "PATIENT"))
                .isEmpty();
        assertThat(verify(auth, "POST", "/api/invoices", "page=2&state=PAID", body, headers, "PATIENT"))
                .isEmpty();
        assertThat(verify(auth, "POST", "/api/invoices", "page=1&state=PAID",
                "{\"amount\":101}".getBytes(StandardCharsets.UTF_8), headers, "PATIENT")).isEmpty();
        assertThat(verify(auth, "POST", "/api/invoices", "page=1&state=PAID", body, headers, "ADMIN"))
                .isEmpty();
    }

    @Test
    void nonceIsSingleUseAndHasRandomValue() {
        InternalAuth auth = new InternalAuth(SECRET, Clock.fixed(NOW, ZoneOffset.UTC));
        Map<String, String> first = auth.sign("GET", "/api/patients", "", EMPTY_BODY, userId, Role.PATIENT);
        Map<String, String> second = auth.sign("GET", "/api/patients", "", EMPTY_BODY, userId, Role.PATIENT);

        assertThat(first.get(InternalAuth.NONCE_HEADER)).isNotEqualTo(second.get(InternalAuth.NONCE_HEADER));
        assertThat(verify(auth, "GET", "/api/patients", "", EMPTY_BODY, first, "PATIENT")).isPresent();
        assertThat(verify(auth, "GET", "/api/patients", "", EMPTY_BODY, first, "PATIENT")).isEmpty();
        assertThat(verify(auth, "GET", "/api/patients", "", EMPTY_BODY, second, "PATIENT")).isPresent();
    }

    @Test
    void canonicalQueryNormalizesPercentEscapeHexCase() {
        assertThat(InternalAuth.canonicalQuery("name=hello%2fworld&tag=a%3ab"))
                .isEqualTo("name=hello%2Fworld&tag=a%3Ab");
    }

    @Test
    void internalSignatureRejectsTimestampOutsideWindow() {
        InternalAuth signer = new InternalAuth(SECRET, Clock.fixed(NOW, ZoneOffset.UTC));
        Map<String, String> headers = signer.sign("GET", "/api/patients", "", EMPTY_BODY, userId, Role.PATIENT);
        InternalAuth later = new InternalAuth(SECRET, Clock.fixed(NOW.plusSeconds(61), ZoneOffset.UTC));

        assertThat(verify(later, "GET", "/api/patients", "", EMPTY_BODY, headers, "PATIENT")).isEmpty();
    }

    @Test
    void userTokenRejectsTamperingExpiryLongLifetimeAndServiceRole() {
        String token = UserToken.issue(SECRET, userId, Role.PATIENT, NOW.plusSeconds(60));

        assertThat(UserToken.verify(SECRET, token, NOW)).isPresent();
        assertThat(UserToken.verify(SECRET, token.replace("PATIENT", "ADMIN"), NOW)).isEmpty();
        assertThat(UserToken.verify(SECRET, token, NOW.plusSeconds(61))).isEmpty();
        assertThat(UserToken.verify(SECRET,
                UserToken.issue(SECRET, userId, Role.ADMIN, NOW.plusSeconds(90_000)), NOW)).isEmpty();
        assertThat(UserToken.verify(SECRET,
                UserToken.issue(SECRET, userId, Role.SERVICE, NOW.plusSeconds(60)), NOW)).isEmpty();
    }

    @Test
    void patientIsScopedToSelf() {
        CurrentUser patient = new CurrentUser(userId, Role.PATIENT);

        assertThat(patient.scopeToSelf(null)).isEqualTo(userId);
        assertThatThrownBy(() -> patient.scopeToSelf(UUID.randomUUID())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(patient::requirePrivileged).isInstanceOf(BusinessException.class);
    }

    @Test
    void shortOrPlaceholderSecretsAreRejected() {
        assertThatThrownBy(() -> new InternalAuth("short")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new InternalAuth("CHANGE_ME_" + SECRET)).isInstanceOf(IllegalStateException.class);
    }
}
