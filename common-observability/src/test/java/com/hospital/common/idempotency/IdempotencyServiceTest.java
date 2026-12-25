package com.hospital.common.idempotency;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/** Hành vi với PostgreSQL thật (rollback, chiếm lại khóa stale) nằm ở AppointmentFlowIT. */
class IdempotencyServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final IdempotencyService service = new IdempotencyService(jdbc, new ObjectMapper(),
            Duration.ofSeconds(60), TransactionOperations.withoutTransaction());

    @Test
    void failureDuringPrepareMarksKeyFailed() {
        when(jdbc.update(contains("INSERT INTO idempotency_keys"), eq("s"), eq("k"), eq("h"))).thenReturn(1);

        assertThatThrownBy(() -> service.execute("s", "k", "h", String.class, () -> {
            throw new IllegalStateException("downstream");
        }, ignored -> "x")).isInstanceOf(IllegalStateException.class);

        verify(jdbc).update(contains("status = 'FAILED'"), any(Object.class), any(Object.class));
    }
}
