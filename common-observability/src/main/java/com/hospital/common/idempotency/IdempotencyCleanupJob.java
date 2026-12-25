package com.hospital.common.idempotency;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/** Dọn định kỳ các Idempotency-Key đã hết hạn lưu giữ. */
public class IdempotencyCleanupJob {

    private static final Logger LOG = LoggerFactory.getLogger(IdempotencyCleanupJob.class);

    private final IdempotencyService service;
    private final Duration retention;

    public IdempotencyCleanupJob(IdempotencyService service, Duration retention) {
        this.service = service;
        this.retention = retention;
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 300_000)
    public void purge() {
        try {
            int removed = service.purgeOlderThan(retention);
            if (removed > 0) {
                LOG.info("idempotency_keys_purged count={}", removed);
            }
        } catch (RuntimeException ex) {
            LOG.warn("idempotency_purge_failed error={}", ex.toString());
        }
    }
}
