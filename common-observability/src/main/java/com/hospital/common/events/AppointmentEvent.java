package com.hospital.common.events;

import java.time.Instant;
import java.util.UUID;

/** Sự kiện vòng đời lịch khám: AppointmentCreated / Rescheduled / Confirmed / Cancelled. */
public record AppointmentEvent(UUID eventId, String eventType, Instant occurredAt, String correlationId,
                               UUID appointmentId, UUID patientId, UUID doctorId, Instant slotStart,
                               Instant slotEnd, Instant previousSlotStart, String status, String reason) {

    public static final String CREATED = "AppointmentCreated";
    public static final String RESCHEDULED = "AppointmentRescheduled";
    public static final String CONFIRMED = "AppointmentConfirmed";
    public static final String CANCELLED = "AppointmentCancelled";
}
