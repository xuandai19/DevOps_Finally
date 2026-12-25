package com.hospital.common.messaging;

import java.util.ArrayList;
import java.util.List;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;

/** Tên exchange/routing key dùng chung và helper khai báo queue consumer kèm dead-letter queue. */
public final class Topology {

    public static final String EVENTS_EXCHANGE = "hospital.events";
    public static final String DEAD_LETTER_EXCHANGE = "hospital.events.dlx";

    public static final String APPOINTMENT_CREATED = "appointment.created";
    public static final String APPOINTMENT_RESCHEDULED = "appointment.rescheduled";
    public static final String APPOINTMENT_CONFIRMED = "appointment.confirmed";
    public static final String APPOINTMENT_CANCELLED = "appointment.cancelled";
    public static final String EXAMINATION_COMPLETED = "examination.completed";
    public static final String INVOICE_CREATED = "invoice.created";
    public static final String INVOICE_PAID = "invoice.paid";

    private Topology() {
    }

    /**
     * Khai báo queue bền vững cho một consumer, bind vào exchange sự kiện theo các routing key,
     * kèm DLQ "<queue>.dlq" nhận message thất bại sau khi hết số lần retry.
     */
    public static Declarables consumerQueue(String queueName, String... routingKeys) {
        Queue queue = QueueBuilder.durable(queueName)
                .withArgument("x-dead-letter-exchange", DEAD_LETTER_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", queueName)
                .build();
        Queue deadLetterQueue = QueueBuilder.durable(queueName + ".dlq").build();
        List<Declarable> declarables = new ArrayList<>();
        declarables.add(queue);
        declarables.add(deadLetterQueue);
        declarables.add(BindingBuilder.bind(deadLetterQueue).to(new DirectExchange(DEAD_LETTER_EXCHANGE))
                .with(queueName));
        for (String routingKey : routingKeys) {
            Binding binding = BindingBuilder.bind(queue).to(new TopicExchange(EVENTS_EXCHANGE)).with(routingKey);
            declarables.add(binding);
        }
        return new Declarables(declarables);
    }
}
