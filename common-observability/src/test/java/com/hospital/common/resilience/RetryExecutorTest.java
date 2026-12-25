package com.hospital.common.resilience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RetryExecutorTest {

    private final RetryExecutor retry = new RetryExecutor(3, Duration.ofMillis(1), 2.0, Duration.ofMillis(5));

    @Test
    void retriesTransientFailureThenSucceeds() {
        AtomicInteger calls = new AtomicInteger();
        String result = retry.execute("op", () -> {
            if (calls.incrementAndGet() < 3) {
                throw new IllegalStateException("temporary");
            }
            return "ok";
        }, ex -> true);
        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
    }

    @Test
    void stopsAfterMaxAttempts() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retry.execute("op", () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("always");
        }, ex -> true)).isInstanceOf(IllegalStateException.class);
        assertThat(calls).hasValue(3);
    }

    @Test
    void doesNotRetryNonTransientFailure() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retry.execute("op", () -> {
            calls.incrementAndGet();
            throw new IllegalArgumentException("permanent");
        }, ex -> false)).isInstanceOf(IllegalArgumentException.class);
        assertThat(calls).hasValue(1);
    }
}
