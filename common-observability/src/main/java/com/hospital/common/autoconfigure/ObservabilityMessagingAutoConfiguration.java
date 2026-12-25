package com.hospital.common.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.correlation.CorrelationIds;
import com.hospital.common.messaging.Topology;
import com.hospital.common.outbox.OutboxRelay;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.boot.autoconfigure.amqp.RabbitTemplateCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hạ tầng RabbitMQ dùng chung: exchange sự kiện + dead-letter exchange, JSON converter,
 * truyền Correlation ID từ header message vào MDC phía consumer và relay cho Transactional Outbox.
 */
@AutoConfiguration(after = {RabbitAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class})
@ConditionalOnClass(RabbitTemplate.class)
@ConditionalOnBean(RabbitTemplate.class)
public class ObservabilityMessagingAutoConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(ObservabilityMessagingAutoConfiguration.class);

    @Bean
    public TopicExchange hospitalEventsExchange() {
        return new TopicExchange(Topology.EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange hospitalDeadLetterExchange() {
        return new DirectExchange(Topology.DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    @ConditionalOnMissingBean(MessageConverter.class)
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    /** Message không tìm được queue đích (mandatory) sẽ được ghi log lỗi thay vì mất âm thầm. */
    @Bean
    public RabbitTemplateCustomizer returnedMessageLogger() {
        return template -> {
            template.setMandatory(true);
            template.setReturnsCallback(returned -> LOG.error(
                    "message_returned_unroutable exchange={} routingKey={} replyText={}",
                    returned.getExchange(), returned.getRoutingKey(), returned.getReplyText()));
        };
    }

    @Bean
    public ContainerCustomizer<SimpleMessageListenerContainer> correlationContainerCustomizer() {
        return container -> container.setAfterReceivePostProcessors(
                ObservabilityMessagingAutoConfiguration::bindCorrelationId);
    }

    private static Message bindCorrelationId(Message message) {
        Object header = message.getMessageProperties().getHeader(CorrelationIds.HEADER);
        MDC.put(CorrelationIds.MDC_KEY, CorrelationIds.resolve(header == null ? null : header.toString()));
        return message;
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBean({JdbcTemplate.class, PlatformTransactionManager.class})
    @ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
    @EnableScheduling
    static class OutboxRelayConfiguration {

        @Bean
        OutboxRelay outboxRelay(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                                RabbitTemplate rabbitTemplate, MeterRegistry meterRegistry,
                                @Value("${app.outbox.batch-size:50}") int batchSize) {
            return new OutboxRelay(jdbc, new TransactionTemplate(transactionManager), rabbitTemplate,
                    meterRegistry, Topology.EVENTS_EXCHANGE, batchSize);
        }
    }
}
