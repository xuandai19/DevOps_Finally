package com.hospital.appointment.config;

import com.hospital.common.messaging.Topology;
import org.springframework.amqp.core.Declarables;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MessagingConfig {

    public static final String EXAMINATION_QUEUE = "appointment-service.examination-completed";

    @Bean
    public Declarables appointmentQueues() {
        return Topology.consumerQueue(EXAMINATION_QUEUE, Topology.EXAMINATION_COMPLETED);
    }
}
