package com.hospital.common.resilience;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Retry có giới hạn: số lần tối đa cố định, exponential backoff + jitter, chỉ retry khi
 * predicate cho là lỗi tạm thời (không bao giờ retry lỗi 4xx nghiệp vụ).
 */
public final class RetryExecutor {

    private static final Logger LOG = LoggerFactory.getLogger(RetryExecutor.class);

    private final int maxAttempts;
    private final Duration initialBackoff;
    private final double multiplier;
    private final Duration maxBackoff;

    public RetryExecutor(int maxAttempts, Duration initialBackoff, double multiplier, Duration maxBackoff) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.maxAttempts = maxAttempts;
        this.initialBackoff = initialBackoff;
        this.multiplier = multiplier;
        this.maxBackoff = maxBackoff;
    }

    public <T> T execute(String operation, Supplier<T> call, Predicate<Throwable> retryable) {
        long backoffMs = initialBackoff.toMillis();
        for (int attempt = 1; ; attempt++) {
            try {
                return call.get();
            } catch (RuntimeException ex) {
                if (attempt >= maxAttempts || !retryable.test(ex)) {
                    throw ex;
                }
                long sleepMs = backoffMs + ThreadLocalRandom.current().nextLong(Math.max(1, backoffMs / 4));
                LOG.warn("retrying operation={} attempt={}/{} backoffMs={} cause={}", operation, attempt,
                        maxAttempts, sleepMs, ex.getClass().getSimpleName());
                sleep(sleepMs);
                backoffMs = Math.min((long) (backoffMs * multiplier), maxBackoff.toMillis());
            }
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Retry bị gián đoạn", e);
        }
    }
}
