package com.hospital.examination.dto;

import com.hospital.examination.domain.Examination;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExaminationResponse(UUID id, UUID appointmentId, UUID patientId, UUID doctorId, String symptoms,
                                  String diagnosis, String prescription, BigDecimal serviceFee, String currency,
                                  Instant examinedAt) {

    public static ExaminationResponse from(Examination e) {
        return new ExaminationResponse(e.getId(), e.getAppointmentId(), e.getPatientId(), e.getDoctorId(),
                e.getSymptoms(), e.getDiagnosis(), e.getPrescription(), e.getServiceFee(), e.getCurrency(),
                e.getExaminedAt());
    }
}
