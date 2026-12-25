package com.hospital.common.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxRelayTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final OutboxRelay relay = new OutboxRelay(jdbc,
            new TransactionTemplate(mock(PlatformTransactionManager.class)), rabbit, meters, "hospital.events", 10);

    private static ResultSet row(UUID id, String routingKey) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("id", UUID.class)).thenReturn(id);
        when(rs.getString("aggregate_id")).thenReturn(id.toString());
        when(rs.getString("event_type")).thenReturn("Test");
        when(rs.getString("routing_key")).thenReturn(routingKey);
        when(rs.getString("payload")).thenReturn("{}");
        return rs;
    }

    @SuppressWarnings("unchecked")
    private void stubRows(ResultSet... resultSets) {
        when(jdbc.query(anyString(), any(RowMapper.class), anyInt())).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(1);
            List<Object> rows = new ArrayList<>();
            for (ResultSet rs : resultSets) {
                rows.add(mapper.mapRow(rs, rows.size()));
            }
            return rows;
        });
    }

    /** Broker luôn ack; routing key "no.queue" bị trả về vì không queue nào bind. */
    private void stubBroker(boolean ack) {
        doAnswer(inv -> {
            String routingKey = inv.getArgument(1);
            CorrelationData correlation = inv.getArgument(3);
            if ("no.queue".equals(routingKey)) {
                correlation.setReturned(new ReturnedMessage(inv.getArgument(2), 312, "NO_ROUTE",
                        "hospital.events", routingKey));
            }
            correlation.getFuture().complete(new CorrelationData.Confirm(ack, ack ? null : "nack"));
            return null;
        }).when(rabbit).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void unroutableEventStaysUnpublishedWhileOthersContinue() throws Exception {
        UUID lost = UUID.randomUUID();
        UUID delivered = UUID.randomUUID();
        stubRows(row(lost, "no.queue"), row(delivered, "invoice.created"));
        stubBroker(true);

        relay.relay();

        verify(jdbc, never()).update(contains("published_at = now()"), eq(lost));
        verify(jdbc).update(contains("last_error = ?"), contains("NO_ROUTE"), eq(lost));
        verify(jdbc).update(contains("published_at = now()"), eq(delivered));
        assertThat(meters.counter("hospital.outbox.failed", "routing_key", "no.queue").count()).isEqualTo(1.0);
    }

    @Test
    void nackStopsTheBatch() throws Exception {
        stubRows(row(UUID.randomUUID(), "invoice.created"), row(UUID.randomUUID(), "invoice.paid"));
        stubBroker(false);

        relay.relay();

        verify(rabbit, times(1)).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        verify(jdbc, never()).update(contains("published_at = now()"), any(UUID.class));
    }
}
