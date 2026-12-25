package com.hospital.common.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Sự kiện hoàn tất khám. Cố ý không chứa chẩn đoán/đơn thuốc (dữ liệu nhạy cảm) trên message bus. */
public record ExaminationCompletedEvent(UUID eventId, Instant occurredAt, String correlationId,
                                        UUID examinationId, UUID appointmentId, UUID patientId, UUID doctorId,
                                        BigDecimal serviceFee, String currency) {

    public static final String TYPE = "ExaminationCompleted";
}
