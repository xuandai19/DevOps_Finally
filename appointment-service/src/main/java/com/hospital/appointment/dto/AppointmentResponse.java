package com.hospital.appointment.dto;

import com.hospital.appointment.domain.Appointment;
import com.hospital.appointment.domain.AppointmentStatus;
import java.time.Instant;
import java.util.UUID;

public record AppointmentResponse(UUID id, UUID patientId, UUID doctorId, Instant slotStart, Instant slotEnd,
                                  AppointmentStatus status, String reason, String cancelReason,
                                  Instant createdAt, Instant updatedAt) {

    public static AppointmentResponse from(Appointment a) {
        return new AppointmentResponse(a.getId(), a.getPatientId(), a.getDoctorId(), a.getSlotStart(),
                a.getSlotEnd(), a.getStatus(), a.getReason(), a.getCancelReason(), a.getCreatedAt(),
                a.getUpdatedAt());
    }
}
