package com.hospital.common.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.idempotency.IdempotencyCleanupJob;
import com.hospital.common.idempotency.IdempotencyService;
import com.hospital.common.outbox.OutboxService;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Idempotency và Outbox dựa trên JdbcTemplate của service (bảng nằm trong schema của chính service). */
@AutoConfiguration(after = JdbcTemplateAutoConfiguration.class,
        afterName = "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration")
@ConditionalOnClass(JdbcTemplate.class)
@ConditionalOnBean(JdbcTemplate.class)
@EnableScheduling
public class ObservabilityDataAutoConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.idempotency.enabled", havingValue = "true", matchIfMissing = true)
    public IdempotencyService idempotencyService(JdbcTemplate jdbc, ObjectMapper mapper,
                                                 @Value("${app.idempotency.stale-after-seconds:60}") long staleSeconds,
                                                 PlatformTransactionManager transactionManager) {
        return new IdempotencyService(jdbc, mapper, Duration.ofSeconds(staleSeconds),
                new TransactionTemplate(transactionManager));
    }

    @Bean
    @ConditionalOnProperty(name = "app.idempotency.enabled", havingValue = "true", matchIfMissing = true)
    public IdempotencyCleanupJob idempotencyCleanupJob(IdempotencyService service,
                                                       @Value("${app.idempotency.retention-hours:24}") long hours) {
        return new IdempotencyCleanupJob(service, Duration.ofHours(hours));
    }

    @Bean
    @ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
    public OutboxService outboxService(JdbcTemplate jdbc, ObjectMapper mapper) {
        return new OutboxService(jdbc, mapper);
    }
}
