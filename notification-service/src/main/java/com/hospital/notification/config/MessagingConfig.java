package com.hospital.notification.config;

import com.hospital.common.messaging.Topology;
import org.springframework.amqp.core.Declarables;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MessagingConfig {

    public static final String EVENTS_QUEUE = "notification-service.events";

    @Bean
    public Declarables notificationQueues() {
        return Topology.consumerQueue(EVENTS_QUEUE, "appointment.*", Topology.EXAMINATION_COMPLETED, "invoice.*");
    }
}
