package com.hospital.notification.dto;

import com.hospital.notification.domain.Notification;
import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(UUID id, UUID eventId, String eventType, UUID patientId, String channel,
                                   String title, String content, String status, String correlationId,
                                   Instant createdAt) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getEventId(), n.getEventType(), n.getPatientId(),
                n.getChannel(), n.getTitle(), n.getContent(), n.getStatus(), n.getCorrelationId(),
                n.getCreatedAt());
    }
}
