package com.hospital.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.correlation.CorrelationIds;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Transactional Outbox: ghi sự kiện vào bảng outbox_events CÙNG transaction với thay đổi nghiệp vụ.
 * OutboxRelay sẽ chuyển sự kiện sang RabbitMQ sau đó, nên không bao giờ "đã lưu DB nhưng mất sự kiện".
 */
public class OutboxService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OutboxService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void append(UUID eventId, String routingKey, String eventType, String aggregateId, Object payload) {
        String json;
        try {
            json = mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không serialize được sự kiện " + eventType, e);
        }
        jdbc.update("INSERT INTO outbox_events (id, aggregate_id, event_type, routing_key, payload, "
                        + "correlation_id) VALUES (?, ?, ?, ?, ?, ?)",
                eventId, aggregateId, eventType, routingKey, json, CorrelationIds.current());
    }
}
