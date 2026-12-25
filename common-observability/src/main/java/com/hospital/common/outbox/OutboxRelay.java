package com.hospital.common.outbox;

import com.hospital.common.correlation.CorrelationIds;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Đọc outbox_events chưa phát và đẩy sang RabbitMQ; chỉ đánh dấu published_at khi broker ack VÀ message không bị
 * trả về (mandatory). Nhiều instance chạy song
 * song vẫn an toàn nhờ FOR UPDATE SKIP LOCKED. Ngữ nghĩa at-least-once: consumer phải idempotent.
 */
public class OutboxRelay {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long CONFIRM_TIMEOUT_MS = 5_000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final RabbitTemplate rabbit;
    private final MeterRegistry meters;
    private final String exchange;
    private final int batchSize;

    public OutboxRelay(JdbcTemplate jdbc, TransactionTemplate tx, RabbitTemplate rabbit, MeterRegistry meters,
                       String exchange, int batchSize) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.rabbit = rabbit;
        this.meters = meters;
        this.exchange = exchange;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    public void relay() {
        try {
            tx.executeWithoutResult(status -> publishBatch());
        } catch (RuntimeException ex) {
            LOG.warn("outbox_relay_failed error={}", ex.toString());
        }
    }

    private void publishBatch() {
        // Sự kiện thất bại quá nhiều lần bị đẩy xuống cuối để không chiếm hết batch của sự kiện lành.
        List<OutboxRow> rows = jdbc.query(
                "SELECT id, aggregate_id, event_type, routing_key, payload, correlation_id FROM outbox_events "
                        + "WHERE published_at IS NULL ORDER BY (attempts >= 20), created_at "
                        + "LIMIT ? FOR UPDATE SKIP LOCKED",
                (rs, i) -> new OutboxRow(rs.getObject("id", UUID.class), rs.getString("aggregate_id"),
                        rs.getString("event_type"), rs.getString("routing_key"), rs.getString("payload"),
                        rs.getString("correlation_id")),
                batchSize);
        Set<String> blockedAggregates = new HashSet<>();
        for (OutboxRow row : rows) {
            // Giữ thứ tự trong cùng một aggregate khi sự kiện trước đó của nó bị trả về.
            if (blockedAggregates.contains(row.aggregateId())) {
                continue;
            }
            if (row.correlationId() != null) {
                MDC.put(CorrelationIds.MDC_KEY, row.correlationId());
            }
            try {
                send(row);
                jdbc.update("UPDATE outbox_events SET published_at = now(), attempts = attempts + 1, "
                        + "last_error = NULL WHERE id = ?", row.id());
                meters.counter("hospital.outbox.published", "routing_key", row.routingKey()).increment();
                LOG.info("outbox_event_published eventId={} routingKey={}", row.id(), row.routingKey());
            } catch (UnroutableMessageException ex) {
                // Lỗi của riêng routing key này (thiếu queue/binding): các aggregate khác vẫn phát tiếp.
                recordFailure(row, ex);
                blockedAggregates.add(row.aggregateId());
            } catch (RuntimeException ex) {
                // Broker nack/timeout/mất kết nối: dừng batch, lần poll sau thử lại.
                recordFailure(row, ex);
                break;
            } finally {
                MDC.remove(CorrelationIds.MDC_KEY);
            }
        }
    }

    private void recordFailure(OutboxRow row, RuntimeException ex) {
        jdbc.update("UPDATE outbox_events SET attempts = attempts + 1, last_error = ? WHERE id = ?",
                truncate(ex.toString()), row.id());
        meters.counter("hospital.outbox.failed", "routing_key", row.routingKey()).increment();
        LOG.warn("outbox_publish_failed eventId={} routingKey={} error={}", row.id(), row.routingKey(),
                ex.toString());
    }

    private void send(OutboxRow row) {
        Message message = MessageBuilder.withBody(
                        row.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setMessageId(row.id().toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setHeader("eventType", row.eventType())
                .build();

        if (row.correlationId() != null) {
            message.getMessageProperties().setHeader(
                    CorrelationIds.HEADER,
                    row.correlationId()
            );
        }

        CorrelationData correlation = new CorrelationData(row.id().toString());

        rabbit.send(exchange, row.routingKey(), message, correlation);

        CorrelationData.Confirm confirm = await(correlation);

        if (!confirm.isAck()) {
            throw new AmqpException("Broker nack: " + confirm.getReason());
        }

        ReturnedMessage returned = correlation.getReturned();

        if (returned != null) {
            throw new UnroutableMessageException(
                    "Message unroutable: routingKey=" + returned.getRoutingKey()
                            + " replyText=" + returned.getReplyText()
            );
        }
    }

    private static CorrelationData.Confirm await(CorrelationData correlation) {
        try {
            return correlation.getFuture().get(CONFIRM_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AmqpException("Bị ngắt khi chờ publisher confirm", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new AmqpException("Không nhận được publisher confirm", ex);
        }
    }

    private static final class UnroutableMessageException extends RuntimeException {

        private UnroutableMessageException(String message) {
            super(message);
        }
    }

    private static String truncate(String value) {
        return value.length() > 500 ? value.substring(0, 500) : value;
    }

    private record OutboxRow(UUID id, String aggregateId, String eventType, String routingKey, String payload,
                             String correlationId) {
    }
}
