package com.hospital.notification.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.events.AppointmentEvent;
import com.hospital.common.events.ExaminationCompletedEvent;
import com.hospital.common.events.InvoiceEvent;
import com.hospital.notification.config.MessagingConfig;
import com.hospital.notification.service.NotificationComposer;
import com.hospital.notification.service.NotificationDraft;
import com.hospital.notification.service.NotificationService;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Một queue nhận mọi sự kiện cần thông báo; phân loại theo routing key. Message hỏng cấu trúc bị đẩy
 * thẳng vào DLQ; lỗi tạm thời được retry (cấu hình ở common-observability.yml) rồi mới vào DLQ.
 */
@Component
public class DomainEventListener {

    private static final Logger LOG = LoggerFactory.getLogger(DomainEventListener.class);

    private final ObjectMapper mapper;
    private final NotificationComposer composer;
    private final NotificationService service;

    public DomainEventListener(ObjectMapper mapper, NotificationComposer composer, NotificationService service) {
        this.mapper = mapper;
        this.composer = composer;
        this.service = service;
    }

    @RabbitListener(queues = MessagingConfig.EVENTS_QUEUE)
    public void onEvent(Message message) {
        String routingKey = message.getMessageProperties().getReceivedRoutingKey();
        LOG.info("event_received routingKey={}", routingKey);
        NotificationDraft draft = parse(routingKey, message.getBody());
        try {
            service.deliver(draft);
        } catch (DataIntegrityViolationException duplicate) {
            if (!String.valueOf(duplicate.getMostSpecificCause().getMessage()).contains("uq_notification_event")) {
                throw duplicate;
            }
            LOG.info("notification_duplicate_ignored eventId={}", draft.eventId());
        }
    }

    private NotificationDraft parse(String routingKey, byte[] body) {
        try {
            if (routingKey.startsWith("appointment.")) {
                return composer.compose(mapper.readValue(body, AppointmentEvent.class));
            }
            if (routingKey.startsWith("examination.")) {
                return composer.compose(mapper.readValue(body, ExaminationCompletedEvent.class));
            }
            if (routingKey.startsWith("invoice.")) {
                return composer.compose(mapper.readValue(body, InvoiceEvent.class));
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw new AmqpRejectAndDontRequeueException("Không đọc được sự kiện " + routingKey, ex);
        }
        throw new AmqpRejectAndDontRequeueException("Routing key không được hỗ trợ: " + routingKey);
    }
}
