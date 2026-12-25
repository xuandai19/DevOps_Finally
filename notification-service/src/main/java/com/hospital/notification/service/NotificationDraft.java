package com.hospital.notification.service;

import java.util.UUID;

/** Nội dung thông báo đã soạn xong, chưa lưu. */
public record NotificationDraft(UUID eventId, String eventType, UUID patientId, String title, String content,
                                String correlationId) {
}
